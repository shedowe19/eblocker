#!/usr/bin/env bash
#
# Local, isolated end-to-end test for tools/apt-server/sync-github-releases.sh
# and tools/apt-server/install-github-sync-cron.sh.
#
# Only localhost is contacted (mock GitHub API on 127.0.0.1). Production
# directories /var/lib/eblocker-apt and /var/lib/eblocker-vm are only read:
# the signing keys are copied into the temporary test APT base (mode
# 0700/0600), and the temporary directory is removed on exit.
#
# SPDX-License-Identifier: EUPL-1.2

set -euo pipefail
umask 022

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
SYNC_SCRIPT="$REPO_ROOT/tools/apt-server/sync-github-releases.sh"
CRON_INSTALLER="$REPO_ROOT/tools/apt-server/install-github-sync-cron.sh"
MOCK_SERVER="$SCRIPT_DIR/mock-github-server.py"

PROD_DEBS="/var/lib/eblocker-vm/debs"
PROD_KEYS="/var/lib/eblocker-apt/keys"
PROD_APT_BASE="/var/lib/eblocker-apt"

PASS_COUNT=0
MOCK_PID=""
TMP_ROOT=""

fail() {
    printf 'FAIL: %s\n' "$*" >&2
    exit 1
}

pass() {
    PASS_COUNT=$((PASS_COUNT + 1))
    printf 'PASS: %s\n' "$*"
}

assert_contains() {
    local file="$1" needle="$2"
    if ! grep -Fq -- "$needle" "$file"; then
        fail "expected '$needle' in $file"
    fi
}

assert_not_contains() {
    local file="$1" needle="$2"
    if grep -Fq -- "$needle" "$file"; then
        fail "unexpected '$needle' in $file"
    fi
}

show_log() {
    local file="$1"
    printf '    --- %s ---\n' "$(basename "$file")"
    sed 's/^/    /' "$file"
    printf '    --- end %s ---\n' "$(basename "$file")"
}

tree_snapshot() {
    local dir="$1"
    if [[ ! -e "$dir" ]]; then
        printf 'missing\n'
        return 0
    fi
    (
        cd "$dir"
        find . -mindepth 1 -printf '%y %m %p %s %T@\n' | LC_ALL=C sort
        find . -type f -print0 | LC_ALL=C sort -z | xargs -0 -r sha256sum
    ) | sha256sum | awk '{print $1}'
}

meta_snapshot() {
    find "$@" -printf '%p\t%y\t%m\t%s\t%T@\n' 2>/dev/null | LC_ALL=C sort | sha256sum | awk '{print $1}'
}

cleanup() {
    local rc=$?
    trap - EXIT
    if [[ -n "${MOCK_PID:-}" ]]; then
        if kill -0 "$MOCK_PID" 2>/dev/null; then
            kill "$MOCK_PID" 2>/dev/null || true
        fi
        wait "$MOCK_PID" 2>/dev/null || true
    fi
    if [[ -n "${TMP_ROOT:-}" && -d "$TMP_ROOT" ]]; then
        rm -rf "$TMP_ROOT"
    fi
    exit "$rc"
}

[[ -x "$SYNC_SCRIPT" ]] || { echo "missing executable $SYNC_SCRIPT" >&2; exit 1; }
[[ -x "$CRON_INSTALLER" ]] || { echo "missing executable $CRON_INSTALLER" >&2; exit 1; }
[[ -f "$MOCK_SERVER" ]] || { echo "missing mock server $MOCK_SERVER" >&2; exit 1; }
[[ -d "$PROD_KEYS" ]] || { echo "missing production key dir $PROD_KEYS" >&2; exit 1; }
[[ -d "$PROD_DEBS" ]] || { echo "missing production source dir $PROD_DEBS" >&2; exit 1; }

PROD_SNAPSHOT_BEFORE="$(meta_snapshot "$PROD_APT_BASE/repo" "$PROD_KEYS" "$PROD_DEBS")"

mkdir -p /tmp/opencode
TMP_ROOT="$(mktemp -d /tmp/opencode/apt-sync-test.XXXXXX)"
chmod 0700 "$TMP_ROOT"
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

APT_BASE="$TMP_ROOT/apt"
APT_SOURCE="$TMP_ROOT/debs"
APT_STATE="$TMP_ROOT/state"
TMP_STAGE="$TMP_ROOT/tmp"
MOCK_ROOT="$TMP_ROOT/mock"
CONFIG_FILE="$TMP_ROOT/github-sync.conf"
PORT_FILE="$TMP_ROOT/mock-port"
LOG_DIR="$TMP_ROOT/logs"
APT_REPO="$APT_BASE/repo"
INRELEASE="$APT_REPO/dists/stable/InRelease"
RELEASE_FILE="$APT_REPO/dists/stable/Release"
PACKAGES_FILE="$APT_REPO/dists/stable/main/binary-amd64/Packages"
PACKAGES_GZ="$APT_REPO/dists/stable/main/binary-amd64/Packages.gz"
PACKAGES_ARM64_FILE="$APT_REPO/dists/stable/main/binary-arm64/Packages"
PACKAGES_ARM64_GZ="$APT_REPO/dists/stable/main/binary-arm64/Packages.gz"
KEYRING="$APT_BASE/keys/eblocker-apt.gpg"

mkdir -p "$APT_BASE" "$APT_SOURCE" "$APT_STATE" "$TMP_STAGE" "$MOCK_ROOT/assets" "$LOG_DIR"

echo "== apt-sync test environment: $TMP_ROOT =="

# Copy signing keys into the isolated test APT base; never print their content.
cp -a "$PROD_KEYS" "$APT_BASE/keys"
chmod 0700 "$APT_BASE/keys"
chmod 0600 "$APT_BASE/keys/eblocker-apt-private.asc"
[[ "$(stat -c '%a' "$APT_BASE/keys")" == "700" ]] || fail "isolated keys dir mode is not 700"
[[ "$(stat -c '%a' "$APT_BASE/keys/eblocker-apt-private.asc")" == "600" ]] || fail "isolated private key mode is not 600"
echo "isolated signing keys copied to $APT_BASE/keys (modes preserved: 0700/0600)"

shopt -s nullglob
ui_candidates=("$PROD_DEBS"/eblocker-ui_*_all.deb)
lists_candidates=("$PROD_DEBS"/eblocker-lists_*_all.deb)
coredns_candidates=("$PROD_DEBS"/eblocker-coredns_*_amd64.deb)
shopt -u nullglob
((${#ui_candidates[@]} > 0)) || fail "no eblocker-ui .deb found in $PROD_DEBS"
((${#lists_candidates[@]} > 0)) || fail "no eblocker-lists .deb found in $PROD_DEBS"
((${#coredns_candidates[@]} > 0)) || fail "no eblocker-coredns .deb found in $PROD_DEBS"

UI_SRC="${ui_candidates[0]}"
LISTS_SRC="${lists_candidates[0]}"
COREDNS_SRC="${coredns_candidates[0]}"
UI_NAME="$(basename "$UI_SRC")"
LISTS_NAME="$(basename "$LISTS_SRC")"
COREDNS_NAME="$(basename "$COREDNS_SRC")"
UI_VERSION="$(dpkg-deb -f "$UI_SRC" Version)"
LISTS_VERSION="$(dpkg-deb -f "$LISTS_SRC" Version)"
COREDNS_VERSION="$(dpkg-deb -f "$COREDNS_SRC" Version)"
UI_SHA="$(sha256sum "$UI_SRC" | awk '{print $1}')"
LISTS_SHA="$(sha256sum "$LISTS_SRC" | awk '{print $1}')"
COREDNS_SHA="$(sha256sum "$COREDNS_SRC" | awk '{print $1}')"

cp "$UI_SRC" "$MOCK_ROOT/assets/$UI_NAME"
cp "$LISTS_SRC" "$MOCK_ROOT/assets/$LISTS_NAME"
printf 'synthetic VM image that must be ignored by the sync\n' > "$MOCK_ROOT/assets/eblocker-test-vm.qcow2"
(
    cd "$MOCK_ROOT/assets"
    LC_ALL=C sha256sum -- "$UI_NAME" "$LISTS_NAME" "eblocker-test-vm.qcow2" > SHA256SUMS
)

make_synthetic_deb() {
    local pkg="$1" version="$2" arch="$3" out="$4" workdir
    workdir="$(mktemp -d "$TMP_ROOT/synth.XXXXXX")"
    mkdir -p "$workdir/DEBIAN"
    cat > "$workdir/DEBIAN/control" <<EOF
Package: $pkg
Version: $version
Architecture: $arch
Maintainer: apt-sync test <test@example.invalid>
Description: synthetic package for apt-sync tests
EOF
    dpkg-deb --root-owner-group --build "$workdir" "$out" >/dev/null
    rm -rf "$workdir"
}

OLD_UI_FILE="eblocker-ui_4.0.0~testold_all.deb"
make_synthetic_deb "eblocker-ui" "4.0.0~testold" "all" "$APT_SOURCE/$OLD_UI_FILE"
cp "$COREDNS_SRC" "$APT_SOURCE/$COREDNS_NAME"
(
    cd "$APT_SOURCE"
    LC_ALL=C sha256sum -- *.deb > SHA256SUMS
)
# Snapshot the initial source state via content/mtime hash of the files.
SOURCE_INITIAL_SNAPSHOT="$(tree_snapshot "$APT_SOURCE")"

cat > "$CONFIG_FILE" <<'EOF'
# Isolated test configuration for GitHub release sync
EBLOCKER_GITHUB_REPO=test/eblocker
EBLOCKER_GITHUB_RELEASE=latest
EOF
chmod 0600 "$CONFIG_FILE"

write_mock_release() {
    local tag="$1" base_id="$2" include_sha="$3" include_debs="$4" draft="$5"
    python3 - "$MOCK_ROOT/release.json" "$tag" "$base_id" "$include_sha" "$include_debs" "$draft" "$UI_NAME" "$LISTS_NAME" <<'PY'
import json
import sys

out_path, tag, base_id, include_sha, include_debs, draft, ui_name, lists_name = sys.argv[1:9]
assets = []
next_id = int(base_id)
if include_sha == "1":
    assets.append({"id": next_id, "name": "SHA256SUMS"})
    next_id += 1
if include_debs == "1":
    assets.append({"id": next_id, "name": ui_name})
    next_id += 1
    assets.append({"id": next_id, "name": lists_name})
    next_id += 1
assets.append({"id": next_id, "name": "eblocker-test-vm.qcow2"})
with open(out_path, "w", encoding="utf-8") as fh:
    json.dump({"tag_name": tag, "draft": draft == "1", "assets": assets}, fh, indent=2)
PY
}

write_mock_release_assets_to() {
    local out_path="$1" tag="$2" draft="$3"
    shift 3
    python3 - "$out_path" "$tag" "$draft" "$@" <<'PY'
import json
import sys

out_path, tag, draft = sys.argv[1:4]
assets = []
for item in sys.argv[4:]:
    asset_id, name = item.split(":", 1)
    assets.append({"id": int(asset_id), "name": name})
with open(out_path, "w", encoding="utf-8") as fh:
    json.dump({"tag_name": tag, "draft": draft == "1", "assets": assets}, fh, indent=2)
PY
}

write_mock_release_assets() {
    write_mock_release_assets_to "$MOCK_ROOT/release.json" "$@"
}

assert_repo_index() {
    local repo="$1" arch="$2"
    shift 2
    python3 - "$repo/dists/stable/main/binary-$arch/Packages" "$repo/pool/main" "$arch" "$@" <<'PY'
import hashlib
import os
import sys

pkg_file, pool_dir, arch = sys.argv[1:4]
expected = {}
for spec in sys.argv[4:]:
    pkg, version, entry_arch, filename = spec.split("|", 3)
    expected[(pkg, version, entry_arch)] = filename

with open(pkg_file, encoding="utf-8") as fh:
    raw = fh.read()
stanzas = {}
for block in raw.strip().split("\n\n"):
    if not block.strip():
        continue
    fields = {}
    for line in block.splitlines():
        if line.startswith((" ", "\t")) or ":" not in line:
            continue
        key, value = line.split(":", 1)
        fields[key.strip()] = value.strip()
    pkg = fields.get("Package")
    if not pkg:
        raise SystemExit(f"{arch}: stanza without Package field")
    key = (pkg, fields.get("Version"), fields.get("Architecture"))
    if key in stanzas:
        raise SystemExit(f"{arch}: duplicate package entry {key}")
    stanzas[key] = fields

if set(stanzas) != set(expected):
    raise SystemExit(f"{arch}: unexpected package set: {sorted(stanzas)} != {sorted(expected)}")


def sha256_file(path):
    hasher = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1024 * 1024), b""):
            hasher.update(chunk)
    return hasher.hexdigest()


for key, filename in expected.items():
    fields = stanzas[key]
    if fields.get("Architecture") not in (arch, "all"):
        raise SystemExit(f"{arch}: wrong architecture in entry {key}: {fields.get('Architecture')}")
    if fields.get("Filename") != f"pool/main/{filename}":
        raise SystemExit(f"{arch}: unexpected Filename for {key}: {fields.get('Filename')}")
    pool_path = os.path.join(pool_dir, filename)
    if not os.path.isfile(pool_path):
        raise SystemExit(f"{arch}: missing pool file {pool_path}")
    if fields.get("SHA256") != sha256_file(pool_path):
        raise SystemExit(f"{arch}: SHA256 mismatch for {filename}")
print(f"{arch}: {len(stanzas)} package entries OK")
PY
}

assert_multiarch_indexes() {
    local repo="$1"
    grep -Fxq "Architectures: amd64 arm64" "$repo/dists/stable/Release" \
        || { sed -n '1,40p' "$repo/dists/stable/Release" >&2; fail "Release Architectures is not 'amd64 arm64'"; }
    for arch in amd64 arm64; do
        [[ -s "$repo/dists/stable/main/binary-$arch/Packages" ]] || fail "missing binary-$arch/Packages"
        [[ -s "$repo/dists/stable/main/binary-$arch/Packages.gz" ]] || fail "missing binary-$arch/Packages.gz"
        gzip -dc "$repo/dists/stable/main/binary-$arch/Packages.gz" \
            | cmp -s - "$repo/dists/stable/main/binary-$arch/Packages" \
            || fail "binary-$arch/Packages.gz does not match Packages"
        grep -Fq "main/binary-$arch/Packages" "$repo/dists/stable/Release" \
            || fail "Release does not list main/binary-$arch/Packages"
        grep -Fq "main/binary-$arch/Packages.gz" "$repo/dists/stable/Release" \
            || fail "Release does not list main/binary-$arch/Packages.gz"
    done
}

write_mock_release "v1.0.0" 1001 1 1 0

python3 "$MOCK_SERVER" --root "$MOCK_ROOT" --port-file "$PORT_FILE" >"$TMP_ROOT/mock-server.log" 2>&1 &
MOCK_PID=$!
for ((i = 0; i < 100; i++)); do
    if [[ -s "$PORT_FILE" ]]; then
        break
    fi
    if ! kill -0 "$MOCK_PID" 2>/dev/null; then
        cat "$TMP_ROOT/mock-server.log" >&2 || true
        fail "mock GitHub server exited before listening"
    fi
    sleep 0.05
done
[[ -s "$PORT_FILE" ]] || fail "mock GitHub server did not create a port file"
MOCK_PORT="$(tr -d '[:space:]' < "$PORT_FILE")"
[[ "$MOCK_PORT" =~ ^[0-9]+$ ]] || fail "invalid mock server port: $MOCK_PORT"
echo "mock GitHub API listening on http://127.0.0.1:$MOCK_PORT (pid $MOCK_PID)"

run_sync() {
    local log_file="$1"
    shift
    local rc=0
    env -u GITHUB_TOKEN \
        TMPDIR="$TMP_STAGE" \
        EBLOCKER_APT_BASE="$APT_BASE" \
        EBLOCKER_APT_SOURCE_DIR="$APT_SOURCE" \
        EBLOCKER_APT_SYNC_STATE_DIR="$APT_STATE" \
        EBLOCKER_GITHUB_SYNC_CONFIG="$CONFIG_FILE" \
        EBLOCKER_GITHUB_SYNC_ENV="$TMP_ROOT/no-such.env" \
        EBLOCKER_GITHUB_API_URL="http://127.0.0.1:$MOCK_PORT" \
        EBLOCKER_GITHUB_SYNC_LOCK="$APT_BASE/.github-sync.lock" \
        "$@" \
        "$SYNC_SCRIPT" >"$log_file" 2>&1 || rc=$?
    return "$rc"
}

# ---------------------------------------------------------------------------
# (0) Dry-run: download, verify, print merge plan, change nothing.
# ---------------------------------------------------------------------------
echo "== test dry-run =="
LOG_DRY="$LOG_DIR/dry-run.log"
rc=0
run_sync "$LOG_DRY" EBLOCKER_GITHUB_SYNC_DRY_RUN=1 || rc=$?
show_log "$LOG_DRY"
[[ $rc -eq 0 ]] || fail "dry-run failed with exit code $rc"
assert_contains "$LOG_DRY" "DRY-RUN"
assert_contains "$LOG_DRY" "replace package eblocker-ui"
assert_contains "$LOG_DRY" "add package eblocker-lists"
assert_contains "$LOG_DRY" "keep $COREDNS_NAME"
[[ "$(tree_snapshot "$APT_SOURCE")" == "$SOURCE_INITIAL_SNAPSHOT" ]] || fail "dry-run modified SOURCE_DIR"
[[ ! -e "$APT_REPO" ]] || fail "dry-run created APT repo"
[[ ! -e "$APT_STATE/last-sync.json" ]] || fail "dry-run wrote sync state"
[[ ! -e "$APT_BASE/.github-sync.lock" ]] || fail "dry-run created lock file in APT base"
[[ -z "$(find "$TMP_STAGE" -mindepth 1 -print -quit)" ]] || fail "dry-run left staging files in TMPDIR"
pass "dry-run downloads/verifies, prints merge plan, writes nothing and cleans staging"

# ---------------------------------------------------------------------------
# (a) First sync: download, verify, replace old eblocker-ui, add eblocker-lists,
#     keep eblocker-coredns, publish signed repo.
# ---------------------------------------------------------------------------
echo "== test (a) first sync =="
LOG_A="$LOG_DIR/first-sync.log"
rc=0
run_sync "$LOG_A" || rc=$?
show_log "$LOG_A"
[[ $rc -eq 0 ]] || fail "(a) first sync failed with exit code $rc"
assert_contains "$LOG_A" "verified package $UI_NAME"
assert_contains "$LOG_A" "verified package $LISTS_NAME"
assert_contains "$LOG_A" "sync complete"

expected_source_files="$(printf '%s\n' "$COREDNS_NAME" "$UI_NAME" "$LISTS_NAME" "SHA256SUMS" | LC_ALL=C sort)"
actual_source_files="$(find "$APT_SOURCE" -mindepth 1 -maxdepth 1 -type f -printf '%f\n' | LC_ALL=C sort)"
[[ "$actual_source_files" == "$expected_source_files" ]] || fail "(a) unexpected SOURCE_DIR contents: $actual_source_files"
[[ ! -e "$APT_SOURCE/$OLD_UI_FILE" ]] || fail "(a) old eblocker-ui package was not replaced"
[[ "$(sha256sum "$APT_SOURCE/$COREDNS_NAME" | awk '{print $1}')" == "$COREDNS_SHA" ]] || fail "(a) eblocker-coredns was not preserved"
[[ "$(sha256sum "$APT_SOURCE/$UI_NAME" | awk '{print $1}')" == "$UI_SHA" ]] || fail "(a) eblocker-ui content mismatch"
[[ "$(sha256sum "$APT_SOURCE/$LISTS_NAME" | awk '{print $1}')" == "$LISTS_SHA" ]] || fail "(a) eblocker-lists content mismatch"
(
    cd "$APT_SOURCE"
    sha256sum -c SHA256SUMS >/dev/null
) || fail "(a) SOURCE_DIR SHA256SUMS does not verify"

if ! python3 - "$APT_STATE/last-sync.json" "$UI_NAME" "$LISTS_NAME" "$UI_SHA" "$LISTS_SHA" "$MOCK_ROOT/assets/SHA256SUMS" <<'PY'
import hashlib
import json
import sys

state_path, ui_name, lists_name, ui_sha, lists_sha, sums_path = sys.argv[1:7]
with open(state_path, encoding="utf-8") as fh:
    state = json.load(fh)
if state.get("tag") != "v1.0.0":
    raise SystemExit(f"unexpected state tag: {state.get('tag')!r}")
if state.get("schema_version") != 2:
    raise SystemExit(f"unexpected state schema_version: {state.get('schema_version')!r}")
if state.get("repository") != "test/eblocker":
    raise SystemExit(f"unexpected state repository: {state.get('repository')!r}")
assets = state.get("assets")
expected_ids = {"SHA256SUMS": 1001, ui_name: 1002, lists_name: 1003}
if not isinstance(assets, dict) or set(assets) != set(expected_ids):
    raise SystemExit(f"unexpected state assets: {sorted(assets) if isinstance(assets, dict) else assets!r}")
if "eblocker-test-vm.qcow2" in assets:
    raise SystemExit("ignored VM image asset must not be in state")
for name, expected_id in expected_ids.items():
    entry = assets[name]
    if not isinstance(entry, dict) or entry.get("id") != expected_id or entry.get("name") != name:
        raise SystemExit(f"invalid state entry for {name}: {entry!r}")
    digest = entry.get("sha256", "")
    if len(digest) != 64:
        raise SystemExit(f"invalid sha256 for {name}")
if assets[ui_name]["sha256"] != ui_sha:
    raise SystemExit("state sha256 mismatch for eblocker-ui")
if assets[lists_name]["sha256"] != lists_sha:
    raise SystemExit("state sha256 mismatch for eblocker-lists")
with open(sums_path, "rb") as fh:
    sums_sha = hashlib.sha256(fh.read()).hexdigest()
if assets["SHA256SUMS"]["sha256"] != sums_sha:
    raise SystemExit("state sha256 mismatch for SHA256SUMS")
print("sync state OK")
PY
then
    fail "(a) sync state assertions failed"
fi

for required in "$INRELEASE" "$RELEASE_FILE" "$APT_REPO/dists/stable/Release.gpg" "$PACKAGES_FILE" "$PACKAGES_GZ" "$PACKAGES_ARM64_FILE" "$PACKAGES_ARM64_GZ" "$APT_REPO/eblocker-apt.gpg" "$APT_REPO/eblocker-apt.asc"; do
    [[ -s "$required" ]] || fail "(a) missing repository file: $required"
done
gpgv --keyring "$KEYRING" "$INRELEASE" >/dev/null 2>&1 || fail "(a) gpgv failed for InRelease"
gpgv --keyring "$KEYRING" "$APT_REPO/dists/stable/Release.gpg" "$RELEASE_FILE" >/dev/null 2>&1 || fail "(a) gpgv failed for Release.gpg/Release"
gzip -dc "$PACKAGES_GZ" | cmp -s - "$PACKAGES_FILE" || fail "(a) Packages.gz does not match Packages"
gzip -dc "$PACKAGES_ARM64_GZ" | cmp -s - "$PACKAGES_ARM64_FILE" || fail "(a) arm64 Packages.gz does not match Packages"
assert_multiarch_indexes "$APT_REPO"
assert_repo_index "$APT_REPO" arm64 \
    "eblocker-ui|$UI_VERSION|all|$UI_NAME" \
    "eblocker-lists|$LISTS_VERSION|all|$LISTS_NAME"
if grep -RIl "PRIVATE KEY" "$APT_REPO" >/dev/null 2>&1; then
    fail "(a) repository contains private key material"
fi
[[ ! -e "$APT_REPO/eblocker-apt-private.asc" ]] || fail "(a) private key file copied into repository"

if ! python3 - "$PACKAGES_FILE" "$APT_SOURCE" "$APT_REPO/pool/main" "$UI_NAME" "$LISTS_NAME" "$COREDNS_NAME" "$UI_VERSION" "$LISTS_VERSION" "$COREDNS_VERSION" <<'PY'
import hashlib
import os
import sys

pkg_file, source_dir, pool_dir, ui_name, lists_name, coredns_name, ui_ver, lists_ver, coredns_ver = sys.argv[1:10]
with open(pkg_file, encoding="utf-8") as fh:
    raw = fh.read()
stanzas = {}
for block in raw.strip().split("\n\n"):
    if not block.strip():
        continue
    fields = {}
    for line in block.splitlines():
        if line.startswith((" ", "\t")) or ":" not in line:
            continue
        key, value = line.split(":", 1)
        fields[key.strip()] = value.strip()
    pkg = fields.get("Package")
    if not pkg:
        raise SystemExit("stanza without Package field")
    stanzas[pkg] = fields
expected = {
    "eblocker-ui": (ui_ver, "all", ui_name),
    "eblocker-lists": (lists_ver, "all", lists_name),
    "eblocker-coredns": (coredns_ver, "amd64", coredns_name),
}
if set(stanzas) != set(expected):
    raise SystemExit(f"unexpected package set: {sorted(stanzas)}")


def sha256_file(path):
    hasher = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1024 * 1024), b""):
            hasher.update(chunk)
    return hasher.hexdigest()


for pkg, (version, arch, filename) in expected.items():
    fields = stanzas[pkg]
    if fields.get("Version") != version:
        raise SystemExit(f"{pkg}: Packages version {fields.get('Version')!r} != {version!r}")
    if fields.get("Architecture") != arch:
        raise SystemExit(f"{pkg}: Packages architecture {fields.get('Architecture')!r} != {arch!r}")
    if fields.get("Filename") != f"pool/main/{filename}":
        raise SystemExit(f"{pkg}: unexpected Filename {fields.get('Filename')!r}")
    pool_path = os.path.join(pool_dir, filename)
    if not os.path.isfile(pool_path):
        raise SystemExit(f"{pkg}: missing pool file {pool_path}")
    if fields.get("SHA256") != sha256_file(pool_path):
        raise SystemExit(f"{pkg}: Packages SHA256 does not match pool file")
    if sha256_file(pool_path) != sha256_file(os.path.join(source_dir, filename)):
        raise SystemExit(f"{pkg}: pool file differs from SOURCE_DIR")
if "4.0.0~testold" in raw:
    raise SystemExit("old eblocker-ui version still present in Packages")
print("Packages metadata OK")
PY
then
    fail "(a) Packages assertions failed"
fi

for package_file in "$UI_NAME" "$LISTS_NAME" "$COREDNS_NAME"; do
    cmp -s "$APT_REPO/pool/main/$package_file" "$APT_SOURCE/$package_file" || fail "(a) pool package differs from source: $package_file"
done

if ! (
    cd "$APT_REPO"
    dpkg-scanpackages --arch amd64 pool/main /dev/null > "$TMP_ROOT/dpkg-scanpackages.out" 2> "$TMP_ROOT/dpkg-scanpackages.err"
    apt-ftparchive packages pool/main > "$TMP_ROOT/apt-ftparchive.out" 2> "$TMP_ROOT/apt-ftparchive.err"
); then
    cat "$TMP_ROOT/dpkg-scanpackages.err" >&2 || true
    cat "$TMP_ROOT/apt-ftparchive.err" >&2 || true
    fail "(a) dpkg-scanpackages or apt-ftparchive failed"
fi
if ! python3 - "$PACKAGES_FILE" "$TMP_ROOT/dpkg-scanpackages.out" "$TMP_ROOT/apt-ftparchive.out" <<'PY'
import sys


def entries(path):
    result = set()
    current = {}
    with open(path, encoding="utf-8") as fh:
        for raw in fh:
            line = raw.rstrip("\n")
            if not line.strip():
                if current.get("Package"):
                    result.add((current.get("Package"), current.get("Version"), current.get("Architecture")))
                current = {}
                continue
            if line[0] in " \t" or ":" not in line:
                continue
            key, value = line.split(":", 1)
            current[key.strip()] = value.strip()
    if current.get("Package"):
        result.add((current.get("Package"), current.get("Version"), current.get("Architecture")))
    return result


base = entries(sys.argv[1])
for other_path in sys.argv[2:]:
    other = entries(other_path)
    if other != base:
        raise SystemExit(f"index mismatch for {other_path}: {sorted(other)} != {sorted(base)}")
print("dpkg-scanpackages and apt-ftparchive indexes OK")
PY
then
    fail "(a) dpkg-scanpackages/apt-ftparchive index comparison failed"
fi

if grep -Fq "eblocker-test-vm.qcow2" "$MOCK_ROOT/requests.log"; then
    fail "(a) ignored VM image asset was requested"
fi
[[ -z "$(find "$TMP_STAGE" -mindepth 1 -print -quit)" ]] || fail "(a) staging files left behind after sync"
pass "(a) first sync verified, merged by package name, and published signed repo"

# ---------------------------------------------------------------------------
# (b) Second run: already up to date, no publish; GITHUB_TOKEN is sent as
#     Authorization bearer and never logged.
# ---------------------------------------------------------------------------
echo "== test (b) second run / already up to date =="
REPO_SNAPSHOT_BEFORE="$(tree_snapshot "$APT_REPO")"
SOURCE_SNAPSHOT_BEFORE="$(tree_snapshot "$APT_SOURCE")"
STATE_SNAPSHOT_BEFORE="$(tree_snapshot "$APT_STATE")"
DUMMY_TOKEN="dummy-github-token-for-local-test-7f3a9c"
printf '%s\n' "$DUMMY_TOKEN" > "$MOCK_ROOT/expected-token"
: > "$MOCK_ROOT/requests.log"
LOG_B="$LOG_DIR/second-run.log"
rc=0
run_sync "$LOG_B" "GITHUB_TOKEN=$DUMMY_TOKEN" || rc=$?
rm -f "$MOCK_ROOT/expected-token"
show_log "$LOG_B"
[[ $rc -eq 0 ]] || fail "(b) second sync failed with exit code $rc"
assert_contains "$LOG_B" "already up to date"
assert_not_contains "$LOG_B" "$DUMMY_TOKEN"
grep -Fq "auth=yes" "$MOCK_ROOT/requests.log" || fail "(b) Authorization header was not sent to mock server"
[[ "$(tree_snapshot "$APT_REPO")" == "$REPO_SNAPSHOT_BEFORE" ]] || fail "(b) second run changed APT repo"
[[ "$(tree_snapshot "$APT_SOURCE")" == "$SOURCE_SNAPSHOT_BEFORE" ]] || fail "(b) second run changed SOURCE_DIR"
[[ "$(tree_snapshot "$APT_STATE")" == "$STATE_SNAPSHOT_BEFORE" ]] || fail "(b) second run changed sync state"
[[ -z "$(find "$TMP_STAGE" -mindepth 1 -print -quit)" ]] || fail "(b) staging files left behind"
pass "(b) second run reports already up to date, does not publish, and does not log token"

# ---------------------------------------------------------------------------
# (c) Tampered SHA256SUMS (same tag/ids): verification fails, nothing changes.
# ---------------------------------------------------------------------------
echo "== test (c) tampered SHA256 =="
REPO_SNAPSHOT_C="$(tree_snapshot "$APT_REPO")"
SOURCE_SNAPSHOT_C="$(tree_snapshot "$APT_SOURCE")"
STATE_SNAPSHOT_C="$(tree_snapshot "$APT_STATE")"
cp "$MOCK_ROOT/assets/SHA256SUMS" "$MOCK_ROOT/assets/SHA256SUMS.good"
python3 - "$MOCK_ROOT/assets/SHA256SUMS" "$UI_NAME" <<'PY'
import sys

sums_path, ui_name = sys.argv[1:3]
lines = []
replaced = 0
with open(sums_path, encoding="utf-8") as fh:
    for raw in fh:
        line = raw.rstrip("\n")
        parts = line.split("  ", 1)
        if len(parts) == 2 and parts[1] == ui_name:
            lines.append("0" * 64 + "  " + ui_name + "\n")
            replaced += 1
        else:
            lines.append(raw)
if replaced != 1:
    raise SystemExit(f"expected to tamper exactly one SHA256SUMS line, got {replaced}")
with open(sums_path, "w", encoding="utf-8") as fh:
    fh.writelines(lines)
PY
LOG_C="$LOG_DIR/tampered-sha.log"
rc=0
run_sync "$LOG_C" || rc=$?
mv "$MOCK_ROOT/assets/SHA256SUMS.good" "$MOCK_ROOT/assets/SHA256SUMS"
show_log "$LOG_C"
[[ $rc -ne 0 ]] || fail "(c) tampered SHA256 sync unexpectedly succeeded"
assert_contains "$LOG_C" "SHA256 verification failed"
assert_contains "$LOG_C" "FAILED"
[[ "$(tree_snapshot "$APT_REPO")" == "$REPO_SNAPSHOT_C" ]] || fail "(c) APT repo changed on failed sync"
[[ "$(tree_snapshot "$APT_SOURCE")" == "$SOURCE_SNAPSHOT_C" ]] || fail "(c) SOURCE_DIR changed on failed sync"
[[ "$(tree_snapshot "$APT_STATE")" == "$STATE_SNAPSHOT_C" ]] || fail "(c) sync state changed on failed sync"
[[ -z "$(find "$TMP_STAGE" -mindepth 1 -print -quit)" ]] || fail "(c) staging files left behind after failed sync"
pass "(c) tampered SHA256 is rejected before publish; repo, source and state unchanged"

# ---------------------------------------------------------------------------
# (d) Missing SHA256SUMS asset: fail before download/publish, nothing changes.
# ---------------------------------------------------------------------------
echo "== test (d) missing SHA256SUMS =="
REPO_SNAPSHOT_D="$(tree_snapshot "$APT_REPO")"
SOURCE_SNAPSHOT_D="$(tree_snapshot "$APT_SOURCE")"
STATE_SNAPSHOT_D="$(tree_snapshot "$APT_STATE")"
write_mock_release "v3.0.0" 3001 0 1 0
LOG_D="$LOG_DIR/missing-sums.log"
rc=0
run_sync "$LOG_D" || rc=$?
show_log "$LOG_D"
[[ $rc -ne 0 ]] || fail "(d) release without SHA256SUMS unexpectedly succeeded"
assert_contains "$LOG_D" "missing SHA256SUMS"
[[ "$(tree_snapshot "$APT_REPO")" == "$REPO_SNAPSHOT_D" ]] || fail "(d) APT repo changed on failed sync"
[[ "$(tree_snapshot "$APT_SOURCE")" == "$SOURCE_SNAPSHOT_D" ]] || fail "(d) SOURCE_DIR changed on failed sync"
[[ "$(tree_snapshot "$APT_STATE")" == "$STATE_SNAPSHOT_D" ]] || fail "(d) sync state changed on failed sync"
[[ -z "$(find "$TMP_STAGE" -mindepth 1 -print -quit)" ]] || fail "(d) staging files left behind after failed sync"
pass "(d) release without SHA256SUMS is rejected; repo, source and state unchanged"

# ---------------------------------------------------------------------------
# (e) Mixed release with amd64 + arm64 + Architecture: all; same package name
#     in both architectures coexists in SOURCE_DIR and in the APT indexes.
# ---------------------------------------------------------------------------
echo "== test (e) mixed amd64 + arm64 + all release =="
COREDNS_ARM64_FILE="eblocker-coredns_${COREDNS_VERSION}_arm64.deb"
cp "$COREDNS_SRC" "$MOCK_ROOT/assets/$COREDNS_NAME"
make_synthetic_deb "eblocker-coredns" "$COREDNS_VERSION" "arm64" "$MOCK_ROOT/assets/$COREDNS_ARM64_FILE"
COREDNS_ARM64_SHA="$(sha256sum "$MOCK_ROOT/assets/$COREDNS_ARM64_FILE" | awk '{print $1}')"
OPENSSH_VERSION="1:10.6p2-1+deb12u0.eblocker1"
OPENSSH_FILEVER="${OPENSSH_VERSION#*:}"
OPENSSH_AMD64_FILE="openssh-client_${OPENSSH_FILEVER}_amd64.deb"
OPENSSH_ARM64_FILE="openssh-client_${OPENSSH_FILEVER}_arm64.deb"
make_synthetic_deb "openssh-client" "$OPENSSH_VERSION" "amd64" "$MOCK_ROOT/assets/$OPENSSH_AMD64_FILE"
make_synthetic_deb "openssh-client" "$OPENSSH_VERSION" "arm64" "$MOCK_ROOT/assets/$OPENSSH_ARM64_FILE"
OPENSSH_AMD64_SHA="$(sha256sum "$MOCK_ROOT/assets/$OPENSSH_AMD64_FILE" | awk '{print $1}')"
OPENSSH_ARM64_SHA="$(sha256sum "$MOCK_ROOT/assets/$OPENSSH_ARM64_FILE" | awk '{print $1}')"
(
    cd "$MOCK_ROOT/assets"
    LC_ALL=C sha256sum -- "$UI_NAME" "$LISTS_NAME" "$COREDNS_NAME" "$COREDNS_ARM64_FILE" \
        "$OPENSSH_AMD64_FILE" "$OPENSSH_ARM64_FILE" "eblocker-test-vm.qcow2" > SHA256SUMS
)
mkdir -p "$MOCK_ROOT/releases"
write_mock_release_assets_to "$MOCK_ROOT/releases/v1.1.0.json" "v1.1.0" "0" \
    "4201:SHA256SUMS" "4202:$UI_NAME" "4203:$LISTS_NAME" "4204:$COREDNS_NAME" "4205:$COREDNS_ARM64_FILE" \
    "4206:$OPENSSH_AMD64_FILE" "4207:$OPENSSH_ARM64_FILE"
LOG_E="$LOG_DIR/multiarch-mixed.log"
rc=0
run_sync "$LOG_E" EBLOCKER_GITHUB_RELEASE=v1.1.0 || rc=$?
show_log "$LOG_E"
[[ $rc -eq 0 ]] || fail "(e) mixed multiarch sync failed with exit code $rc"
assert_contains "$LOG_E" "verified package $COREDNS_ARM64_FILE"
assert_contains "$LOG_E" "verified package $OPENSSH_AMD64_FILE -> $OPENSSH_AMD64_FILE"
assert_contains "$LOG_E" "add package eblocker-coredns (arm64)"
assert_contains "$LOG_E" "replace package eblocker-coredns (amd64)"
assert_contains "$LOG_E" "add package openssh-client (amd64)"
assert_contains "$LOG_E" "add package openssh-client (arm64)"
assert_contains "$LOG_E" "sync complete"
expected_source_files="$(printf '%s\n' "$COREDNS_NAME" "$COREDNS_ARM64_FILE" "$UI_NAME" "$LISTS_NAME" "$OPENSSH_AMD64_FILE" "$OPENSSH_ARM64_FILE" "SHA256SUMS" | LC_ALL=C sort)"
actual_source_files="$(find "$APT_SOURCE" -mindepth 1 -maxdepth 1 -type f -printf '%f\n' | LC_ALL=C sort)"
[[ "$actual_source_files" == "$expected_source_files" ]] || fail "(e) unexpected SOURCE_DIR contents: $actual_source_files"
[[ "$(sha256sum "$APT_SOURCE/$COREDNS_NAME" | awk '{print $1}')" == "$COREDNS_SHA" ]] || fail "(e) amd64 coredns content mismatch"
[[ "$(sha256sum "$APT_SOURCE/$COREDNS_ARM64_FILE" | awk '{print $1}')" == "$COREDNS_ARM64_SHA" ]] || fail "(e) arm64 coredns content mismatch"
[[ "$(sha256sum "$APT_SOURCE/$OPENSSH_AMD64_FILE" | awk '{print $1}')" == "$OPENSSH_AMD64_SHA" ]] || fail "(e) amd64 openssh content mismatch"
[[ "$(sha256sum "$APT_SOURCE/$OPENSSH_ARM64_FILE" | awk '{print $1}')" == "$OPENSSH_ARM64_SHA" ]] || fail "(e) arm64 openssh content mismatch"
(
    cd "$APT_SOURCE"
    sha256sum -c SHA256SUMS >/dev/null
) || fail "(e) SOURCE_DIR SHA256SUMS does not verify"

if ! python3 - "$APT_STATE/last-sync.json" "$UI_NAME" "$LISTS_NAME" "$COREDNS_NAME" "$COREDNS_ARM64_FILE" \
    "$OPENSSH_AMD64_FILE" "$OPENSSH_ARM64_FILE" "$OPENSSH_VERSION" <<'PY'
import json
import sys

(state_path, ui_name, lists_name, coredns_amd64, coredns_arm64,
 openssh_amd64, openssh_arm64, openssh_version) = sys.argv[1:9]
with open(state_path, encoding="utf-8") as fh:
    state = json.load(fh)
if state.get("tag") != "v1.1.0":
    raise SystemExit(f"unexpected state tag: {state.get('tag')!r}")
if state.get("schema_version") != 2:
    raise SystemExit(f"unexpected schema_version: {state.get('schema_version')!r}")
assets = state.get("assets", {})
expected_assets = {"SHA256SUMS", ui_name, lists_name, coredns_amd64, coredns_arm64,
                   openssh_amd64, openssh_arm64}
if set(assets) != expected_assets:
    raise SystemExit(f"unexpected state assets: {sorted(assets)}")
packages = state.get("packages", {})
if len(packages) != 6:
    raise SystemExit(f"unexpected package count in state: {len(packages)}")
arch_by_pkg = {}
for canonical, entry in packages.items():
    arch_by_pkg[(entry.get("package"), entry.get("architecture"))] = (canonical, entry)
for key in [("eblocker-ui", "all"), ("eblocker-lists", "all"),
            ("eblocker-coredns", "amd64"), ("eblocker-coredns", "arm64"),
            ("openssh-client", "amd64"), ("openssh-client", "arm64")]:
    if key not in arch_by_pkg:
        raise SystemExit(f"missing package/arch in state: {key}")
if arch_by_pkg[("eblocker-coredns", "amd64")][0] != coredns_amd64:
    raise SystemExit("amd64 coredns canonical filename mismatch")
if arch_by_pkg[("eblocker-coredns", "arm64")][0] != coredns_arm64:
    raise SystemExit("arm64 coredns canonical filename mismatch")
if arch_by_pkg[("openssh-client", "amd64")][0] != openssh_amd64:
    raise SystemExit("amd64 openssh canonical filename mismatch")
if arch_by_pkg[("openssh-client", "arm64")][0] != openssh_arm64:
    raise SystemExit("arm64 openssh canonical filename mismatch")
for arch in ("amd64", "arm64"):
    entry = arch_by_pkg[("openssh-client", arch)][1]
    if entry.get("version") != openssh_version:
        raise SystemExit(f"{arch} openssh state version lost epoch: {entry.get('version')!r}")
print("multiarch sync state OK")
PY
then
    fail "(e) multiarch sync state assertions failed"
fi

gpgv --keyring "$KEYRING" "$INRELEASE" >/dev/null 2>&1 || fail "(e) gpgv failed for InRelease"
assert_multiarch_indexes "$APT_REPO"
assert_repo_index "$APT_REPO" amd64 \
    "eblocker-ui|$UI_VERSION|all|$UI_NAME" \
    "eblocker-lists|$LISTS_VERSION|all|$LISTS_NAME" \
    "eblocker-coredns|$COREDNS_VERSION|amd64|$COREDNS_NAME" \
    "openssh-client|$OPENSSH_VERSION|amd64|$OPENSSH_AMD64_FILE"
assert_repo_index "$APT_REPO" arm64 \
    "eblocker-ui|$UI_VERSION|all|$UI_NAME" \
    "eblocker-lists|$LISTS_VERSION|all|$LISTS_NAME" \
    "eblocker-coredns|$COREDNS_VERSION|arm64|$COREDNS_ARM64_FILE" \
    "openssh-client|$OPENSSH_VERSION|arm64|$OPENSSH_ARM64_FILE"
pool_files="$(find "$APT_REPO/pool/main" -maxdepth 1 -type f -name '*.deb' -printf '%f\n' | LC_ALL=C sort | tr '\n' ' ')"
expected_pool="$(
    printf '%s\n' "eblocker-coredns_${COREDNS_VERSION}_amd64.deb" \
        "eblocker-coredns_${COREDNS_VERSION}_arm64.deb" \
        "eblocker-lists_${LISTS_VERSION}_all.deb" \
        "eblocker-ui_${UI_VERSION}_all.deb" \
        "$OPENSSH_AMD64_FILE" "$OPENSSH_ARM64_FILE" | LC_ALL=C sort | tr '\n' ' '
)"
[[ "$pool_files" == "$expected_pool" ]] || fail "(e) unexpected pool contents: $pool_files"
pass "(e) mixed release publishes multiarch and epoch packages side by side"

# ---------------------------------------------------------------------------
# (f) Daily lists-only release replaces only eblocker-lists_all and keeps both
#     coredns architectures; '~' -> '.' asset alias still maps to canonical.
# ---------------------------------------------------------------------------
echo "== test (f) lists-only release preserves arm64 packages =="
NEW_LISTS_VERSION="3.1.0~daily+20261221000000"
NEW_LISTS_CANONICAL="eblocker-lists_${NEW_LISTS_VERSION}_all.deb"
NEW_LISTS_ASSET="eblocker-lists_3.1.0.daily+20261221000000_all.deb"
make_synthetic_deb "eblocker-lists" "$NEW_LISTS_VERSION" "all" "$MOCK_ROOT/assets/$NEW_LISTS_CANONICAL"
cp "$MOCK_ROOT/assets/$NEW_LISTS_CANONICAL" "$MOCK_ROOT/assets/$NEW_LISTS_ASSET"
NEW_LISTS_SHA="$(sha256sum "$MOCK_ROOT/assets/$NEW_LISTS_CANONICAL" | awk '{print $1}')"
(
    cd "$MOCK_ROOT/assets"
    LC_ALL=C sha256sum -- "$NEW_LISTS_CANONICAL" > SHA256SUMS
)
write_mock_release_assets_to "$MOCK_ROOT/releases/lists-20261221000000.json" "lists-20261221000000" "0" \
    "5201:SHA256SUMS" "5202:$NEW_LISTS_ASSET"
LOG_F="$LOG_DIR/lists-arm64.log"
rc=0
run_sync "$LOG_F" EBLOCKER_GITHUB_RELEASE=lists-20261221000000 || rc=$?
show_log "$LOG_F"
[[ $rc -eq 0 ]] || fail "(f) lists-only sync failed with exit code $rc"
assert_contains "$LOG_F" "replace package eblocker-lists (all)"
assert_contains "$LOG_F" "verified package $NEW_LISTS_ASSET -> $NEW_LISTS_CANONICAL"
assert_contains "$LOG_F" "keep $COREDNS_NAME"
assert_contains "$LOG_F" "keep $COREDNS_ARM64_FILE"
assert_contains "$LOG_F" "keep $OPENSSH_AMD64_FILE"
assert_contains "$LOG_F" "keep $OPENSSH_ARM64_FILE"
expected_source_files="$(printf '%s\n' "$COREDNS_NAME" "$COREDNS_ARM64_FILE" "$UI_NAME" "$NEW_LISTS_CANONICAL" "$OPENSSH_AMD64_FILE" "$OPENSSH_ARM64_FILE" "SHA256SUMS" | LC_ALL=C sort)"
actual_source_files="$(find "$APT_SOURCE" -mindepth 1 -maxdepth 1 -type f -printf '%f\n' | LC_ALL=C sort)"
[[ "$actual_source_files" == "$expected_source_files" ]] || fail "(f) unexpected SOURCE_DIR contents: $actual_source_files"
[[ ! -e "$APT_SOURCE/$LISTS_NAME" ]] || fail "(f) old eblocker-lists package was not replaced"
[[ "$(sha256sum "$APT_SOURCE/$NEW_LISTS_CANONICAL" | awk '{print $1}')" == "$NEW_LISTS_SHA" ]] || fail "(f) new eblocker-lists content mismatch"
(
    cd "$APT_SOURCE"
    sha256sum -c SHA256SUMS >/dev/null
) || fail "(f) SOURCE_DIR SHA256SUMS does not verify after lists sync"
gpgv --keyring "$KEYRING" "$INRELEASE" >/dev/null 2>&1 || fail "(f) gpgv failed for InRelease"
assert_multiarch_indexes "$APT_REPO"
assert_repo_index "$APT_REPO" amd64 \
    "eblocker-ui|$UI_VERSION|all|$UI_NAME" \
    "eblocker-lists|$NEW_LISTS_VERSION|all|$NEW_LISTS_CANONICAL" \
    "eblocker-coredns|$COREDNS_VERSION|amd64|$COREDNS_NAME" \
    "openssh-client|$OPENSSH_VERSION|amd64|$OPENSSH_AMD64_FILE"
assert_repo_index "$APT_REPO" arm64 \
    "eblocker-ui|$UI_VERSION|all|$UI_NAME" \
    "eblocker-lists|$NEW_LISTS_VERSION|all|$NEW_LISTS_CANONICAL" \
    "eblocker-coredns|$COREDNS_VERSION|arm64|$COREDNS_ARM64_FILE" \
    "openssh-client|$OPENSSH_VERSION|arm64|$OPENSSH_ARM64_FILE"
REPO_SNAPSHOT_F="$(tree_snapshot "$APT_REPO")"
SOURCE_SNAPSHOT_F="$(tree_snapshot "$APT_SOURCE")"
STATE_SNAPSHOT_F="$(tree_snapshot "$APT_STATE")"
LOG_F2="$LOG_DIR/lists-arm64-up-to-date.log"
rc=0
run_sync "$LOG_F2" EBLOCKER_GITHUB_RELEASE=lists-20261221000000 || rc=$?
show_log "$LOG_F2"
[[ $rc -eq 0 ]] || fail "(f) second lists-only sync failed with exit code $rc"
assert_contains "$LOG_F2" "already up to date"
[[ "$(tree_snapshot "$APT_REPO")" == "$REPO_SNAPSHOT_F" ]] || fail "(f) up-to-date lists run changed APT repo"
[[ "$(tree_snapshot "$APT_SOURCE")" == "$SOURCE_SNAPSHOT_F" ]] || fail "(f) up-to-date lists run changed SOURCE_DIR"
[[ "$(tree_snapshot "$APT_STATE")" == "$STATE_SNAPSHOT_F" ]] || fail "(f) up-to-date lists run changed state"

# Legacy state files without schema_version (schema 1) must remain readable.
cp "$APT_STATE/last-sync.json" "$TMP_ROOT/state-schema2.json"
python3 - "$APT_STATE/last-sync.json" <<'PY'
import json
import sys

state_path = sys.argv[1]
with open(state_path, encoding="utf-8") as fh:
    state = json.load(fh)
state.pop("schema_version", None)
with open(state_path, "w", encoding="utf-8") as fh:
    json.dump(state, fh, indent=2, sort_keys=True)
    fh.write("\n")
PY
LOG_F_LEGACY="$LOG_DIR/lists-arm64-legacy-state.log"
rc=0
run_sync "$LOG_F_LEGACY" EBLOCKER_GITHUB_RELEASE=lists-20261221000000 || rc=$?
show_log "$LOG_F_LEGACY"
[[ $rc -eq 0 ]] || fail "(f) schema-1 state sync failed with exit code $rc"
assert_contains "$LOG_F_LEGACY" "already up to date"
mv "$TMP_ROOT/state-schema2.json" "$APT_STATE/last-sync.json"
pass "(f) lists-only release keeps amd64 and arm64 coredns and maps the '~' alias"

# ---------------------------------------------------------------------------
# (g) Duplicate package/architecture in one release is rejected.
# ---------------------------------------------------------------------------
echo "== test (g) duplicate package/architecture rejection =="
DUP_COREDNS_VERSION="0.9-999"
DUP_COREDNS_AMD64="eblocker-coredns_${DUP_COREDNS_VERSION}_amd64.deb"
make_synthetic_deb "eblocker-coredns" "$DUP_COREDNS_VERSION" "amd64" "$MOCK_ROOT/assets/$DUP_COREDNS_AMD64"
write_mock_release_assets "v9.0.0" "0" "6201:SHA256SUMS" "6202:$COREDNS_NAME" "6203:$DUP_COREDNS_AMD64"
REPO_SNAPSHOT_G="$(tree_snapshot "$APT_REPO")"
SOURCE_SNAPSHOT_G="$(tree_snapshot "$APT_SOURCE")"
STATE_SNAPSHOT_G="$(tree_snapshot "$APT_STATE")"
LOG_G="$LOG_DIR/duplicate-arch.log"
rc=0
run_sync "$LOG_G" || rc=$?
show_log "$LOG_G"
[[ $rc -ne 0 ]] || fail "(g) release with duplicate package/architecture unexpectedly succeeded"
assert_contains "$LOG_G" "multiple .deb assets for package eblocker-coredns architecture amd64"
[[ "$(tree_snapshot "$APT_REPO")" == "$REPO_SNAPSHOT_G" ]] || fail "(g) APT repo changed on failed sync"
[[ "$(tree_snapshot "$APT_SOURCE")" == "$SOURCE_SNAPSHOT_G" ]] || fail "(g) SOURCE_DIR changed on failed sync"
[[ "$(tree_snapshot "$APT_STATE")" == "$STATE_SNAPSHOT_G" ]] || fail "(g) sync state changed on failed sync"
[[ -z "$(find "$TMP_STAGE" -mindepth 1 -print -quit)" ]] || fail "(g) staging files left behind after failed sync"
pass "(g) duplicate package/architecture release asset is rejected; repo, source and state unchanged"

# ---------------------------------------------------------------------------
# Bonus: install-github-sync-cron.sh (isolated paths, no production /etc/cron.d)
# ---------------------------------------------------------------------------
echo "== test install-github-sync-cron.sh (isolated paths) =="
INSTALLER_CRON="$TMP_ROOT/installer/cron/eblocker-github-sync"
INSTALLER_CONFIG="$TMP_ROOT/installer/etc/eblocker-github-sync.conf"
INSTALLER_LOG="$TMP_ROOT/installer/log/eblocker-github-sync.log"
INSTALLER_ENV="$TMP_ROOT/installer/etc/eblocker-github-sync.env"

run_cron_installer() {
    local log_file="$1"
    shift
    local rc=0
    env -u GITHUB_TOKEN \
        EBLOCKER_GITHUB_SYNC_CRON_FILE="$INSTALLER_CRON" \
        EBLOCKER_GITHUB_SYNC_CONFIG="$INSTALLER_CONFIG" \
        EBLOCKER_GITHUB_SYNC_LOG_FILE="$INSTALLER_LOG" \
        EBLOCKER_GITHUB_SYNC_ENV="$INSTALLER_ENV" \
        "$@" \
        "$CRON_INSTALLER" >"$log_file" 2>&1 || rc=$?
    return "$rc"
}

LOG_INSTALL1="$LOG_DIR/cron-install-1.log"
rc=0
run_cron_installer "$LOG_INSTALL1" "EBLOCKER_GITHUB_REPO=test/eblocker" "GITHUB_TOKEN=$DUMMY_TOKEN" || rc=$?
show_log "$LOG_INSTALL1"
[[ $rc -eq 0 ]] || fail "cron installer failed with exit code $rc"
[[ "$(stat -c '%a' "$INSTALLER_CRON")" == "644" ]] || fail "cron file mode is not 644"
[[ "$(stat -c '%a' "$INSTALLER_CONFIG")" == "600" ]] || fail "config file mode is not 600"
assert_contains "$INSTALLER_CRON" "*/15 * * * * root $SYNC_SCRIPT >> $INSTALLER_LOG 2>&1"
assert_contains "$INSTALLER_CRON" "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
assert_contains "$INSTALLER_CONFIG" "EBLOCKER_GITHUB_REPO=test/eblocker"
assert_contains "$INSTALLER_CONFIG" "EBLOCKER_APT_ARCH=amd64 arm64"
assert_not_contains "$INSTALLER_CONFIG" "GITHUB_TOKEN"
assert_not_contains "$INSTALLER_CRON" "GITHUB_TOKEN"
assert_not_contains "$LOG_INSTALL1" "$DUMMY_TOKEN"

LOG_INSTALL2="$LOG_DIR/cron-install-2.log"
rc=0
run_cron_installer "$LOG_INSTALL2" "EBLOCKER_GITHUB_REPO=test/eblocker" || rc=$?
show_log "$LOG_INSTALL2"
[[ $rc -eq 0 ]] || fail "second cron installer run failed with exit code $rc"
assert_contains "$LOG_INSTALL2" "unchanged $INSTALLER_CRON"
assert_contains "$LOG_INSTALL2" "unchanged $INSTALLER_CONFIG"

DRY_ROOT="$TMP_ROOT/installer-dry"
mkdir -p "$DRY_ROOT"
LOG_INSTALL_DRY="$LOG_DIR/cron-install-dry.log"
rc=0
env -u GITHUB_TOKEN \
    EBLOCKER_GITHUB_SYNC_CRON_FILE="$DRY_ROOT/cron" \
    EBLOCKER_GITHUB_SYNC_CONFIG="$DRY_ROOT/config" \
    EBLOCKER_GITHUB_SYNC_LOG_FILE="$DRY_ROOT/sync.log" \
    EBLOCKER_GITHUB_SYNC_ENV="$DRY_ROOT/env" \
    EBLOCKER_GITHUB_REPO=test/eblocker \
    "$CRON_INSTALLER" --dry-run >"$LOG_INSTALL_DRY" 2>&1 || rc=$?
show_log "$LOG_INSTALL_DRY"
[[ $rc -eq 0 ]] || fail "cron installer --dry-run failed with exit code $rc"
assert_contains "$LOG_INSTALL_DRY" "DRY-RUN"
[[ -z "$(find "$DRY_ROOT" -mindepth 1 -print -quit)" ]] || fail "cron installer --dry-run created files"
pass "cron installer writes 0644 cron + 0600 non-secret config, is idempotent, supports --dry-run"

# ---------------------------------------------------------------------------
# Production safety check
# ---------------------------------------------------------------------------
PROD_SNAPSHOT_AFTER="$(meta_snapshot "$PROD_APT_BASE/repo" "$PROD_KEYS" "$PROD_DEBS")"
[[ "$PROD_SNAPSHOT_BEFORE" == "$PROD_SNAPSHOT_AFTER" ]] || fail "production APT repo/keys/source metadata changed during test"
pass "production APT repo, signing keys and source directory metadata unchanged"

echo
printf 'ALL APT SYNC TESTS PASSED (%d checks)\n' "$PASS_COUNT"
