#!/usr/bin/env bash
#
# Copyright 2026 eBlocker Open Source GmbH
#
# Licensed under the EUPL, Version 1.2 or - as soon they will be
# approved by the European Commission - subsequent versions of the EUPL
# (the "License"). You may not use this work except in compliance with the
# License. You may obtain a copy of the License at:
#
#   https://joinup.ec.europa.eu/page/eupl-text-11-12
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
# WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
# License for the specific language governing permissions and limitations
# under the License.
#
# Synchronize .deb release assets and SHA256SUMS from a GitHub release into
# the local APT source directory, merge them by package name (packages not in
# the release stay in place), and republish the signed local APT repository.
#
# SPDX-License-Identifier: EUPL-1.2

set -euo pipefail
umask 022

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
PUBLISH_SCRIPT="$SCRIPT_DIR/publish.sh"

log() {
    printf '[%s] [github-sync] %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$*"
}

die() {
    printf '[%s] [github-sync] ERROR: %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$*" >&2
    exit 1
}

log_file_lines() {
    local prefix="$1"
    local file="$2"
    local line
    while IFS= read -r line || [[ -n "$line" ]]; do
        log "$prefix$line"
    done < "$file"
}

usage() {
    cat <<EOF
Usage: $(basename "$0") [--help]

Download and verify .deb assets from a GitHub release, merge them into the
local APT source directory by package name, and republish the signed APT
repository with publish.sh.

Configuration is read from the environment and from optional KEY=VALUE files
(environment variables take precedence):
  EBLOCKER_GITHUB_SYNC_CONFIG       Config file (default: /etc/eblocker-github-sync.conf)
  EBLOCKER_GITHUB_SYNC_ENV          Optional secret env file (default: /etc/eblocker-github-sync.env)
  EBLOCKER_GITHUB_REPO              owner/repo (default: derived from git remote origin)
  EBLOCKER_GITHUB_RELEASE           Tag or "latest" (default: latest)
  EBLOCKER_GITHUB_API_URL           GitHub API base URL (default: https://api.github.com)
  GITHUB_TOKEN                      Optional bearer token for private repositories
  EBLOCKER_APT_SOURCE_DIR           APT source directory (default: /var/lib/eblocker-vm/debs)
  EBLOCKER_APT_SYNC_STATE_DIR       Sync state directory (default: /var/lib/eblocker-apt/sync)
  EBLOCKER_GITHUB_SYNC_LOCK         Lock file (default: \$EBLOCKER_APT_BASE/.github-sync.lock)
  EBLOCKER_GITHUB_SYNC_DRY_RUN      1 = download/verify/print plan only, no writes
  EBLOCKER_APT_BASE, EBLOCKER_APT_KEYS_DIR, EBLOCKER_APT_REPO_DIR, ... are
  passed through to publish.sh (see publish.sh --help). EBLOCKER_APT_ARCH
  defaults to "amd64 arm64" when not configured.
EOF
}

ALLOWED_CONFIG_KEYS=" EBLOCKER_GITHUB_REPO EBLOCKER_GITHUB_RELEASE EBLOCKER_GITHUB_API_URL GITHUB_TOKEN EBLOCKER_APT_SOURCE_DIR EBLOCKER_APT_SYNC_STATE_DIR EBLOCKER_GITHUB_SYNC_DRY_RUN EBLOCKER_GITHUB_SYNC_LOCK EBLOCKER_APT_BASE EBLOCKER_APT_KEYS_DIR EBLOCKER_APT_REPO_DIR EBLOCKER_APT_SUITE EBLOCKER_APT_COMPONENT EBLOCKER_APT_ARCH EBLOCKER_APT_KEEP_OLD "

load_kv_file() {
    local file="$1"
    local raw line key value first last mode
    [[ -r "$file" ]] || return 0

    # Never load a token from a file that is readable by other users.
    if grep -Eq '^[[:space:]]*(export[[:space:]]+)?GITHUB_TOKEN[[:space:]]*=' "$file"; then
        mode="$(stat -c '%a' "$file")"
        case "$mode" in
            400|600) ;;
            *) die "refusing to load GITHUB_TOKEN from $file with mode $mode (require 0400 or 0600)" ;;
        esac
    fi

    while IFS= read -r raw || [[ -n "$raw" ]]; do
        line="${raw%$'\r'}"
        line="${line#"${line%%[![:space:]]*}"}"
        line="${line%"${line##*[![:space:]]}"}"
        if [[ -z "$line" || "${line:0:1}" == "#" ]]; then
            continue
        fi
        if [[ "$line" =~ ^export[[:space:]]+ ]]; then
            line="${line#export}"
            line="${line#"${line%%[![:space:]]*}"}"
        fi
        if [[ "$line" != *=* ]]; then
            die "invalid line in $file: expected KEY=VALUE"
        fi
        key="${line%%=*}"
        value="${line#*=}"
        key="${key#"${key%%[![:space:]]*}"}"
        key="${key%"${key##*[![:space:]]}"}"
        value="${value#"${value%%[![:space:]]*}"}"
        value="${value%"${value##*[![:space:]]}"}"
        if [[ ! "$key" =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]]; then
            die "invalid key in $file"
        fi
        if [[ " $ALLOWED_CONFIG_KEYS " != *" $key "* ]]; then
            die "unknown configuration key '$key' in $file"
        fi
        if ((${#value} >= 2)); then
            first="${value:0:1}"
            last="${value: -1}"
            if [[ ( "$first" == '"' && "$last" == '"' ) || ( "$first" == "'" && "$last" == "'" ) ]]; then
                value="${value:1:${#value}-2}"
            fi
        fi
        if ! declare -p "$key" >/dev/null 2>&1; then
            printf -v "$key" '%s' "$value"
        fi
    done < "$file"
}

derive_repo_from_git() {
    local url path
    url="$(git -C "$REPO_ROOT" remote get-url origin 2>/dev/null || true)"
    [[ -n "$url" ]] || return 1
    url="${url%/}"
    if [[ "$url" =~ ^[^/@:]+@[^/:]+:(.+)$ ]]; then
        path="${BASH_REMATCH[1]}"
    elif [[ "$url" =~ ^[A-Za-z][A-Za-z0-9+.-]*://[^/]+/(.+)$ ]]; then
        path="${BASH_REMATCH[1]}"
    else
        return 1
    fi
    path="${path%.git}"
    path="${path#/}"
    path="${path%/}"
    if [[ "$path" =~ ^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$ ]]; then
        printf '%s\n' "$path"
    else
        return 1
    fi
}

if (($# > 0)); then
    case "$1" in
        -h|--help)
            usage
            exit 0
            ;;
        *)
            die "unknown argument: $1 (use --help)"
            ;;
    esac
fi

# Optional configuration files: environment wins over env file, which wins
# over the regular config file.
load_kv_file "${EBLOCKER_GITHUB_SYNC_CONFIG:-/etc/eblocker-github-sync.conf}"
load_kv_file "${EBLOCKER_GITHUB_SYNC_ENV:-/etc/eblocker-github-sync.env}"

REPO="${EBLOCKER_GITHUB_REPO:-}"
if [[ -z "$REPO" ]]; then
    if ! REPO="$(derive_repo_from_git)"; then
        die "EBLOCKER_GITHUB_REPO is not set and could not be derived from git remote 'origin' in $REPO_ROOT (set EBLOCKER_GITHUB_REPO=owner/repo)"
    fi
    log "using repository $REPO derived from git remote origin"
fi
if [[ ! "$REPO" =~ ^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$ ]]; then
    die "invalid EBLOCKER_GITHUB_REPO '$REPO' (expected owner/repo)"
fi
if [[ "${REPO%%/*}" == "." || "${REPO%%/*}" == ".." || "${REPO#*/}" == "." || "${REPO#*/}" == ".." ]]; then
    die "invalid EBLOCKER_GITHUB_REPO '$REPO'"
fi

RELEASE="${EBLOCKER_GITHUB_RELEASE:-latest}"
[[ -n "$RELEASE" ]] || die "EBLOCKER_GITHUB_RELEASE must not be empty"
if [[ "$RELEASE" =~ [[:cntrl:]] ]]; then
    die "invalid EBLOCKER_GITHUB_RELEASE (contains control characters)"
fi

API_URL="${EBLOCKER_GITHUB_API_URL:-https://api.github.com}"
API_URL="${API_URL%/}"
if [[ ! "$API_URL" =~ ^https?://[^[:space:]]+$ ]]; then
    die "invalid EBLOCKER_GITHUB_API_URL '$API_URL' (expected http:// or https:// URL)"
fi

SOURCE_DIR="${EBLOCKER_APT_SOURCE_DIR:-/var/lib/eblocker-vm/debs}"
STATE_DIR="${EBLOCKER_APT_SYNC_STATE_DIR:-/var/lib/eblocker-apt/sync}"
DRY_RUN="${EBLOCKER_GITHUB_SYNC_DRY_RUN:-0}"
case "$DRY_RUN" in
    0|1) ;;
    *) die "EBLOCKER_GITHUB_SYNC_DRY_RUN must be 0 or 1" ;;
esac
APT_BASE="${EBLOCKER_APT_BASE:-/var/lib/eblocker-apt}"
LOCK_FILE="${EBLOCKER_GITHUB_SYNC_LOCK:-$APT_BASE/.github-sync.lock}"
GITHUB_TOKEN="${GITHUB_TOKEN:-}"
if [[ "$GITHUB_TOKEN" =~ [[:cntrl:]] ]]; then
    die "GITHUB_TOKEN contains control characters"
fi

# Variables read from a config file are plain shell variables; export the
# publish.sh settings explicitly so config-file values reach publish.sh too.
# Publish amd64 and arm64 by default so multiarch repositories stay complete
# even when no EBLOCKER_APT_ARCH override is configured.
if [[ -z "${EBLOCKER_APT_ARCH:-}" ]]; then
    EBLOCKER_APT_ARCH="amd64 arm64"
fi
export EBLOCKER_APT_ARCH
export EBLOCKER_APT_BASE="$APT_BASE"
for publish_var in EBLOCKER_APT_KEYS_DIR EBLOCKER_APT_REPO_DIR EBLOCKER_APT_SUITE EBLOCKER_APT_COMPONENT EBLOCKER_APT_KEEP_OLD; do
    if declare -p "$publish_var" >/dev/null 2>&1; then
        export "${publish_var?}"
    fi
done

for tool in python3 curl sha256sum dpkg-deb flock stat date find awk grep gzip install mktemp mv rm chmod; do
    command -v "$tool" >/dev/null 2>&1 || die "required tool not found: $tool"
done
[[ -d "$SOURCE_DIR" ]] || die "APT source directory not found: $SOURCE_DIR"

if [[ "$DRY_RUN" == "1" ]]; then
    log "dry-run enabled: no writes to SOURCE_DIR, APT repository, or sync state"
else
    [[ -x "$PUBLISH_SCRIPT" ]] || die "missing executable publish script: $PUBLISH_SCRIPT"
    mkdir -p "$(dirname "$LOCK_FILE")"
    exec 9>"$LOCK_FILE"
    flock 9
fi

WORK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/eblocker-github-sync.XXXXXX")"
chmod 0700 "$WORK_DIR"
DOWNLOADS_DIR="$WORK_DIR/downloads"
CANDIDATE_DIR="$WORK_DIR/candidate"
mkdir -p "$DOWNLOADS_DIR" "$CANDIDATE_DIR"
NEW_SRC=""
OLD_SRC=""
STATE_TMP=""

cleanup() {
    if [[ -n "${NEW_SRC:-}" && -d "${NEW_SRC:-}" ]]; then
        rm -rf "$NEW_SRC" || true
    fi
    if [[ -n "${OLD_SRC:-}" && -d "${OLD_SRC:-}" ]]; then
        if [[ ! -e "$SOURCE_DIR" ]]; then
            mv "$OLD_SRC" "$SOURCE_DIR" 2>/dev/null || true
        else
            rm -rf "$OLD_SRC" || true
        fi
    fi
    if [[ -n "${STATE_TMP:-}" && -f "${STATE_TMP:-}" ]]; then
        rm -f "$STATE_TMP" || true
    fi
    if [[ -n "${WORK_DIR:-}" && -d "${WORK_DIR:-}" ]]; then
        rm -rf "$WORK_DIR" || true
    fi
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

CURL_AUTH_ARGS=()
if [[ -n "$GITHUB_TOKEN" ]]; then
    CURL_CONFIG_FILE="$WORK_DIR/curl-auth.conf"
    escaped_token="${GITHUB_TOKEN//\\/\\\\}"
    escaped_token="${escaped_token//\"/\\\"}"
    (
        umask 077
        printf 'header = "Authorization: Bearer %s"\n' "$escaped_token" > "$CURL_CONFIG_FILE"
    )
    chmod 0600 "$CURL_CONFIG_FILE"
    CURL_AUTH_ARGS=(-K "$CURL_CONFIG_FILE")
fi

fetch_url() {
    local url="$1"
    local dest="$2"
    local label="$3"
    local accept="${4:-}"
    # Abort stalled transfers after 20 s below 1 KiB/s so --retry can open a
    # fresh connection (some GitHub asset CDN endpoints occasionally stall).
    local -a curl_args=(--fail --silent --show-error --location --retry 4 --retry-delay 2 --connect-timeout 15 --max-time 300 --speed-limit 1024 --speed-time 20 --output "$dest")
    if [[ -n "$accept" ]]; then
        curl_args+=(-H "Accept: $accept")
    fi
    if ((${#CURL_AUTH_ARGS[@]} > 0)); then
        curl_args+=("${CURL_AUTH_ARGS[@]}")
    fi
    if ! curl "${curl_args[@]}" "$url" 2> "$WORK_DIR/curl-error.log"; then
        if [[ -s "$WORK_DIR/curl-error.log" ]]; then
            log_file_lines "curl: " "$WORK_DIR/curl-error.log"
        fi
        die "download failed: $label"
    fi
}

RELEASE_JSON="$WORK_DIR/release.json"
if [[ "$RELEASE" == "latest" ]]; then
    release_api_url="$API_URL/repos/$REPO/releases/latest"
else
    encoded_release="$(python3 -c 'import sys, urllib.parse; print(urllib.parse.quote(sys.argv[1], safe=""))' "$RELEASE")"
    release_api_url="$API_URL/repos/$REPO/releases/tags/$encoded_release"
fi

log "fetching GitHub release metadata for $REPO (release=$RELEASE)"
fetch_url "$release_api_url" "$RELEASE_JSON" "release metadata for $REPO ($RELEASE)"
[[ -s "$RELEASE_JSON" ]] || die "GitHub release metadata response is empty"

TAG_FILE="$WORK_DIR/release.tag"
SHA_TSV="$WORK_DIR/release.sha.tsv"
DEBS_TSV="$WORK_DIR/release.debs.tsv"
if ! python3 - "$RELEASE_JSON" "$TAG_FILE" "$SHA_TSV" "$DEBS_TSV" 2> "$WORK_DIR/release-parse.err" <<'PY'
import json
import re
import sys

release_path, tag_path, sha_path, debs_path = sys.argv[1:5]


def fail(message):
    print(f"error: {message}", file=sys.stderr)
    raise SystemExit(1)


try:
    with open(release_path, encoding="utf-8") as fh:
        rel = json.load(fh)
except (OSError, ValueError) as exc:
    fail(f"cannot parse release JSON: {exc}")

if not isinstance(rel, dict):
    fail("release JSON is not an object")

tag = rel.get("tag_name")
if not isinstance(tag, str) or not tag or any(ord(c) < 32 or ord(c) == 127 for c in tag):
    fail("release JSON has no valid tag_name")
if rel.get("draft"):
    fail(f"release {tag} is a draft; refusing to sync")

assets = rel.get("assets")
if not isinstance(assets, list):
    fail("release JSON has no assets list")

name_re = re.compile(r"^[A-Za-z0-9][A-Za-z0-9.+~:_-]*$")
deb_re = re.compile(r"^(?P<pkg>[a-z0-9][a-z0-9+.-]+)_(?P<version>[^_/\\\s]+)_(?P<arch>all|amd64|arm64)\.deb$")

shas = []
debs = []
seen_names = set()
for asset in assets:
    if not isinstance(asset, dict):
        fail("release asset entry is not an object")
    name = asset.get("name")
    if not isinstance(name, str) or not name:
        fail("release asset has no name")
    is_sha = name == "SHA256SUMS"
    is_deb = name.endswith(".deb")
    if not is_sha and not is_deb:
        continue
    if name in seen_names:
        fail(f"duplicate release asset name: {name}")
    seen_names.add(name)
    if not name_re.fullmatch(name):
        fail(f"unsafe release asset name: {name!r}")
    asset_id = asset.get("id")
    if isinstance(asset_id, bool) or not isinstance(asset_id, (int, str)) or not str(asset_id).isdigit():
        fail(f"release asset {name} has invalid id")
    asset_id = int(asset_id)
    url = asset.get("browser_download_url")
    if not isinstance(url, str) or not re.match(r"^https?://[^\s]+$", url):
        fail(f"release asset {name} has invalid download URL")
    if is_sha:
        shas.append((asset_id, name, url))
    else:
        match = deb_re.fullmatch(name)
        if not match:
            fail(f"release asset does not match <package>_<version>_<arch>.deb: {name}")
        debs.append((asset_id, name, url, match.group("pkg"), match.group("version"), match.group("arch")))

if not shas:
    fail(f"release {tag} is missing SHA256SUMS asset")
if len(shas) > 1:
    fail(f"release {tag} has multiple SHA256SUMS assets")
if not debs:
    fail(f"release {tag} contains no .deb assets")

package_architectures = set()
for row in debs:
    key = (row[3], row[5])
    if key in package_architectures:
        fail(f"release {tag} contains multiple .deb assets for package {row[3]} architecture {row[5]}")
    package_architectures.add(key)
debs.sort(key=lambda row: row[1])

with open(tag_path, "w", encoding="utf-8") as out:
    out.write(tag + "\n")
with open(sha_path, "w", encoding="utf-8") as out:
    asset_id, name, url = shas[0]
    out.write(f"{asset_id}\t{name}\t{url}\n")
with open(debs_path, "w", encoding="utf-8") as out:
    for asset_id, name, url, pkg, version, arch in debs:
        out.write(f"{asset_id}\t{name}\t{url}\t{pkg}\t{version}\t{arch}\n")
PY
then
    if [[ -s "$WORK_DIR/release-parse.err" ]]; then
        log_file_lines "" "$WORK_DIR/release-parse.err"
    fi
    die "invalid release metadata for $REPO ($RELEASE)"
fi

TAG_NAME="$(cat "$TAG_FILE")"
if [[ "$RELEASE" != "latest" && "$TAG_NAME" != "$RELEASE" ]]; then
    die "release tag mismatch: requested '$RELEASE', API returned '$TAG_NAME'"
fi
log "release tag: $TAG_NAME"

if ! IFS=$'\t' read -r SHA_ID SHA_NAME SHA_URL < "$SHA_TSV"; then
    die "internal error: incomplete SHA256SUMS manifest"
fi
[[ "$SHA_NAME" == "SHA256SUMS" && -n "$SHA_ID" && -n "$SHA_URL" ]] || die "internal error: invalid SHA256SUMS manifest"

log "downloading SHA256SUMS (asset id $SHA_ID)"
# Use the GitHub API asset endpoint (not browser_download_url): it also works
# for private repositories with a bearer token and redirects to the signed
# download URL. The Accept header requests the raw asset bytes.
fetch_url "$API_URL/repos/$REPO/releases/assets/$SHA_ID" "$DOWNLOADS_DIR/SHA256SUMS" "asset $SHA_NAME" "application/octet-stream"
[[ -s "$DOWNLOADS_DIR/SHA256SUMS" ]] || die "downloaded asset is empty: SHA256SUMS"
SHA_ASSET_SHA256="$(sha256sum "$DOWNLOADS_DIR/SHA256SUMS" | awk '{print $1}')"

check_up_to_date() {
    python3 - "$STATE_DIR/last-sync.json" "$TAG_FILE" "$SHA_TSV" "$DEBS_TSV" "$SOURCE_DIR" "$REPO" "$SHA_ASSET_SHA256" <<'PY'
import hashlib
import json
import os
import re
import sys

state_path, tag_path, sha_path, debs_path, source_dir, repo, sha_asset_sha256 = sys.argv[1:8]


def result(ok, message):
    print(message)
    raise SystemExit(0 if ok else 1)


def read_tsv(path):
    rows = []
    with open(path, encoding="utf-8") as fh:
        for raw in fh:
            raw = raw.rstrip("\n")
            if raw:
                rows.append(raw.split("\t"))
    return rows


try:
    with open(state_path, encoding="utf-8") as fh:
        state = json.load(fh)
except (OSError, ValueError):
    result(False, "no valid sync state")
if not isinstance(state, dict):
    result(False, "invalid sync state")
schema_version = state.get("schema_version", 1)
if isinstance(schema_version, bool) or not isinstance(schema_version, int) or schema_version not in (1, 2):
    result(False, f"unsupported sync state schema: {schema_version!r}")
if state.get("repository") != repo:
    result(False, "repository differs from state")
with open(tag_path, encoding="utf-8") as fh:
    tag = fh.read().rstrip("\n")
if state.get("tag") != tag:
    result(False, f"release tag changed ({state.get('tag')!r} -> {tag!r})")
assets = state.get("assets")
if not isinstance(assets, dict):
    result(False, "invalid sync state assets")

sha_rows = read_tsv(sha_path)
deb_rows = read_tsv(debs_path)
if len(sha_rows) != 1:
    result(False, "invalid SHA256SUMS manifest")
expected = {}
sha_id, sha_name = sha_rows[0][0], sha_rows[0][1]
expected[sha_name] = str(sha_id)
deb_asset_names = set()
for row in deb_rows:
    if len(row) != 6:
        result(False, "invalid package manifest")
    expected[row[1]] = str(row[0])
    deb_asset_names.add(row[1])

if set(assets.keys()) != set(expected.keys()):
    result(False, "release asset set changed")
for name, expected_id in expected.items():
    entry = assets.get(name)
    if not isinstance(entry, dict):
        result(False, f"invalid state entry for {name}")
    if entry.get("name") != name:
        result(False, f"invalid state name for {name}")
    try:
        state_id = int(entry.get("id"))
    except (TypeError, ValueError):
        result(False, f"invalid state asset id for {name}")
    if str(state_id) != expected_id:
        result(False, f"asset id changed for {name}")
    digest = entry.get("sha256")
    if not isinstance(digest, str) or not re.fullmatch(r"[0-9a-f]{64}", digest):
        result(False, f"invalid state sha256 for {name}")

sha_entry = assets.get(sha_name)
if not isinstance(sha_entry, dict) or sha_entry.get("sha256") != sha_asset_sha256:
    result(False, "SHA256SUMS asset content changed")

expected_by_asset = {}
for row in deb_rows:
    if len(row) != 6:
        result(False, "invalid package manifest")
    _asset_id, asset_name, _url, pkg, _version, arch = row
    if asset_name in expected_by_asset:
        result(False, f"duplicate package manifest entry for {asset_name}")
    expected_by_asset[asset_name] = {
        "package": pkg,
        "architecture": arch,
    }

packages = state.get("packages")
if not isinstance(packages, dict) or len(packages) != len(expected_by_asset):
    result(False, "invalid state packages")
mapped_assets = set()
for canonical, pkg_entry in packages.items():
    if not isinstance(pkg_entry, dict):
        result(False, f"invalid package state for {canonical}")
    pkg = pkg_entry.get("package")
    version = pkg_entry.get("version")
    arch = pkg_entry.get("architecture")
    asset_name = pkg_entry.get("asset")
    if (not isinstance(pkg, str) or not pkg
            or not isinstance(version, str) or not version
            or arch not in ("all", "amd64", "arm64")):
        result(False, f"invalid package metadata for {canonical}")
    # Debian filenames omit an epoch while control Version keeps it; accept
    # both representations when revalidating existing sync state.
    expected_canonical = f"{pkg}_{version.split(':', 1)[1] if ':' in version else version}_{arch}.deb"
    if canonical != expected_canonical:
        result(False, f"canonical package name differs from state metadata: {canonical}")
    if not isinstance(asset_name, str) or asset_name not in expected_by_asset:
        result(False, f"invalid asset mapping for {canonical}")
    if asset_name in mapped_assets:
        result(False, f"asset mapped to multiple packages: {asset_name}")
    mapped_assets.add(asset_name)
    expected_pkg = expected_by_asset[asset_name]
    if pkg != expected_pkg["package"] or arch != expected_pkg["architecture"]:
        result(False, f"package metadata differs from release manifest for {canonical}")
    alias = canonical.replace("~", ".")
    if asset_name != canonical and asset_name != alias:
        result(False, f"asset filename alias mismatch for {canonical}: {asset_name}")
    digest = pkg_entry.get("sha256")
    if not isinstance(digest, str) or not re.fullmatch(r"[0-9a-f]{64}", digest):
        result(False, f"invalid package sha256 for {canonical}")
    if assets[asset_name]["sha256"] != digest:
        result(False, f"package hash differs from asset state for {canonical}")
    path = os.path.join(source_dir, canonical)
    if not os.path.isfile(path):
        result(False, f"source package missing: {canonical}")
    hasher = hashlib.sha256()
    try:
        with open(path, "rb") as fh:
            for chunk in iter(lambda: fh.read(1024 * 1024), b""):
                hasher.update(chunk)
    except OSError:
        result(False, f"source package unreadable: {canonical}")
    if hasher.hexdigest() != digest:
        result(False, f"source package hash mismatch: {canonical}")
if mapped_assets != deb_asset_names:
    result(False, "release asset mapping changed")

result(True, "state and source packages match release")
PY
}

if [[ -f "$STATE_DIR/last-sync.json" ]]; then
    if UP_REASON="$(check_up_to_date)"; then
        log "already up to date ($UP_REASON; release $TAG_NAME, repository $REPO)"
        exit 0
    else
        log "sync needed: $UP_REASON"
    fi
else
    log "no sync state found; full sync required"
fi

while IFS=$'\t' read -r asset_id name _rest; do
    log "downloading $name (asset id $asset_id)"
    fetch_url "$API_URL/repos/$REPO/releases/assets/$asset_id" "$DOWNLOADS_DIR/$name" "asset $name" "application/octet-stream"
    # Asset bytes are verified against canonical filenames in SHA256SUMS below.
    [[ -s "$DOWNLOADS_DIR/$name" ]] || die "downloaded asset is empty: $name"
done < "$DEBS_TSV"

if ! python3 - "$DOWNLOADS_DIR/SHA256SUMS" "$WORK_DIR/sums.tsv" 2> "$WORK_DIR/sums-parse.err" <<'PY'
import re
import sys

sums_path, out_path = sys.argv[1:3]
entries = []
seen = set()
with open(sums_path, encoding="utf-8") as fh:
    for lineno, raw in enumerate(fh, 1):
        line = raw.rstrip("\n").rstrip("\r")
        if not line.strip():
            continue
        match = re.fullmatch(r"([0-9a-fA-F]{64})[ \t]+\*?(.+)", line)
        if not match:
            raise SystemExit(f"error: malformed SHA256SUMS line {lineno}")
        digest = match.group(1).lower()
        name = match.group(2)
        if "/" in name or "\\" in name or name in (".", "..") or any(ord(c) < 32 or ord(c) == 127 for c in name):
            raise SystemExit(f"error: unsafe filename in SHA256SUMS line {lineno}")
        if name in seen:
            raise SystemExit(f"error: duplicate SHA256SUMS entry for {name}")
        seen.add(name)
        entries.append((digest, name))
if not entries:
    raise SystemExit("error: SHA256SUMS is empty")
with open(out_path, "w", encoding="utf-8") as out:
    for digest, name in entries:
        out.write(f"{digest}\t{name}\n")
PY
then
    if [[ -s "$WORK_DIR/sums-parse.err" ]]; then
        log_file_lines "" "$WORK_DIR/sums-parse.err"
    fi
    die "invalid SHA256SUMS for release $TAG_NAME"
fi

VERIFIED_DEBS_TSV="$WORK_DIR/verified-debs.tsv"
: > "$VERIFIED_DEBS_TSV"
while IFS=$'\t' read -r asset_id name _rest; do
    file="$DOWNLOADS_DIR/$name"
    [[ -f "$file" && ! -L "$file" ]] || die "downloaded package missing or not a regular file: $name"
    if ! ctl_pkg="$(dpkg-deb -f "$file" Package 2>/dev/null)"; then
        die "cannot read Package control field from $name"
    fi
    if ! ctl_ver="$(dpkg-deb -f "$file" Version 2>/dev/null)"; then
        die "cannot read Version control field from $name"
    fi
    if ! ctl_arch="$(dpkg-deb -f "$file" Architecture 2>/dev/null)"; then
        die "cannot read Architecture control field from $name"
    fi
    if [[ -z "$ctl_pkg" || -z "$ctl_ver" || -z "$ctl_arch" ]]; then
        die "incomplete control metadata in $name"
    fi
    case "$ctl_arch" in
        all|amd64|arm64) ;;
        *) die "unsupported architecture '$ctl_arch' in $name (expected all, amd64 or arm64)" ;;
    esac
    # The canonical Debian filename uses the control metadata without an epoch
    # (OpenSSH backports use Version 1:10.6p2-... but filename 10.6p2-...).
    # GitHub release asset uploads replace '~' in filenames with '.', so accept
    # the asset name when it equals the canonical name or the '~' -> '.' alias
    # (eblocker-lists uses 3.1.0~daily+<timestamp>).
    canonical="${ctl_pkg}_${ctl_ver#*:}_${ctl_arch}.deb"
    alias="$(printf '%s' "$canonical" | tr '~' '.')"
    if [[ "$name" != "$canonical" && "$name" != "$alias" ]]; then
        die "package filename/control mismatch for release asset $name: control=$ctl_pkg $ctl_ver $ctl_arch (expected $canonical)"
    fi
    expected_sha="$(awk -F'\t' -v n="$canonical" '$2 == n { print $1; exit }' "$WORK_DIR/sums.tsv")"
    [[ -n "$expected_sha" ]] || die "SHA256SUMS has no entry for $canonical (release asset $name)"
    sha256="$(sha256sum "$file" | awk '{print $1}')"
    [[ "$sha256" == "$expected_sha" ]] || die "SHA256 verification failed for release $TAG_NAME: FAILED $name ($canonical): expected $expected_sha, got $sha256"
    printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\n' "$asset_id" "$name" "$canonical" "$sha256" "$ctl_pkg" "$ctl_ver" "$ctl_arch" >> "$VERIFIED_DEBS_TSV"
    log "verified package $name -> $canonical ($ctl_arch, sha256 $sha256)"
done < "$DEBS_TSV"

declare -A RELEASE_PKG_ARCHES=()
while IFS=$'\t' read -r asset_id name canonical sha256 pkg _version arch; do
    key="$pkg/$arch"
    if [[ -n "${RELEASE_PKG_ARCHES[$key]+x}" ]]; then
        die "release $TAG_NAME contains duplicate package $pkg for architecture $arch"
    fi
    RELEASE_PKG_ARCHES["$key"]="$canonical"
done < "$VERIFIED_DEBS_TSV"

shopt -s nullglob
existing_debs=("$SOURCE_DIR"/*.deb)
shopt -u nullglob
declare -A KEPT_FILES=()
declare -A REMOVED_BY_KEY=()
for deb in "${existing_debs[@]}"; do
    base="$(basename "$deb")"
    stem="${base%.deb}"
    IFS='_' read -r old_pkg old_ver old_arch old_extra <<< "$stem"
    if [[ -z "$old_pkg" || -z "$old_ver" || -z "$old_arch" || -n "${old_extra:-}" ]]; then
        die "unexpected .deb filename in source directory: $base"
    fi
    if [[ ! "$old_pkg" =~ ^[a-z0-9][a-z0-9+.-]+$ ]]; then
        die "unexpected package name in source directory filename: $base"
    fi
    case "$old_arch" in
        all|amd64|arm64) ;;
        *) die "unexpected architecture in source directory filename: $base" ;;
    esac
    old_key="$old_pkg/$old_arch"
    if [[ -n "${RELEASE_PKG_ARCHES[$old_key]+x}" ]]; then
        REMOVED_BY_KEY["$old_key"]="${REMOVED_BY_KEY[$old_key]:-}${REMOVED_BY_KEY[$old_key]:+ }$base"
    else
        KEPT_FILES["$base"]="$deb"
    fi
done

kept_names=()
if ((${#KEPT_FILES[@]} > 0)); then
    mapfile -t kept_names < <(printf '%s\n' "${!KEPT_FILES[@]}" | LC_ALL=C sort)
fi
log "merge plan for release $TAG_NAME:"
while IFS=$'\t' read -r asset_id name canonical sha256 pkg _version arch; do
    key="$pkg/$arch"
    old_list="${REMOVED_BY_KEY[$key]:-}"
    if [[ -n "$old_list" ]]; then
        log "  replace package $pkg ($arch): remove [$old_list], add $canonical"
    else
        log "  add package $pkg ($arch): $canonical"
    fi
done < "$VERIFIED_DEBS_TSV"
for base in "${kept_names[@]}"; do
    log "  keep $base"
done

CANDIDATE_DIR="$WORK_DIR/candidate"
mkdir -p "$CANDIDATE_DIR"
chmod 0755 "$CANDIDATE_DIR"
for base in "${kept_names[@]}"; do
    install -m 0644 "${KEPT_FILES[$base]}" "$CANDIDATE_DIR/$base"
done
while IFS=$'\t' read -r asset_id name canonical sha256 pkg _version arch; do
    install -m 0644 "$DOWNLOADS_DIR/$name" "$CANDIDATE_DIR/$canonical"
done < "$VERIFIED_DEBS_TSV"

(
    cd "$CANDIDATE_DIR"
    LC_ALL=C sha256sum -- *.deb > SHA256SUMS
)
chmod 0644 "$CANDIDATE_DIR/SHA256SUMS"

if [[ "$DRY_RUN" == "1" ]]; then
    log "DRY-RUN complete for release $TAG_NAME: downloads verified and merge plan prepared; SOURCE_DIR, APT repository, and sync state were not modified"
    exit 0
fi

log "publishing merged package set with publish.sh (source: candidate)"
if ! "$PUBLISH_SCRIPT" "$CANDIDATE_DIR" > "$WORK_DIR/publish.log" 2>&1; then
    while IFS= read -r line; do
        log "publish: $line"
    done < "$WORK_DIR/publish.log"
    die "publish.sh failed for release $TAG_NAME; SOURCE_DIR left unchanged"
fi
while IFS= read -r line; do
    log "publish: $line"
done < "$WORK_DIR/publish.log"

SRC_PARENT="$(dirname "$SOURCE_DIR")"
SRC_NAME="$(basename "$SOURCE_DIR")"
src_mode="$(stat -c '%a' "$SOURCE_DIR")"
NEW_SRC="$(mktemp -d "$SRC_PARENT/.${SRC_NAME}.sync-new.XXXXXX")"
chmod "$src_mode" "$NEW_SRC"
for deb in "$CANDIDATE_DIR"/*.deb; do
    install -m 0644 "$deb" "$NEW_SRC/"
done
install -m 0644 "$CANDIDATE_DIR/SHA256SUMS" "$NEW_SRC/SHA256SUMS"
# Preserve unrelated entries in SOURCE_DIR; only .deb files and SHA256SUMS are managed by the sync.
while IFS= read -r -d '' entry; do
    base="$(basename "$entry")"
    if [[ "$base" == *.deb || "$base" == "SHA256SUMS" ]]; then
        continue
    fi
    cp -a "$entry" "$NEW_SRC/$base"
done < <(find "$SOURCE_DIR" -mindepth 1 -maxdepth 1 -print0)

OLD_SRC="${NEW_SRC}.old"
[[ ! -e "$OLD_SRC" ]] || die "backup path already exists: $OLD_SRC"
if ! mv "$SOURCE_DIR" "$OLD_SRC"; then
    die "failed to move SOURCE_DIR aside for update: $SOURCE_DIR"
fi
if ! mv "$NEW_SRC" "$SOURCE_DIR"; then
    mv "$OLD_SRC" "$SOURCE_DIR" || true
    die "failed to activate updated SOURCE_DIR; previous contents restored"
fi
NEW_SRC=""
log "updated SOURCE_DIR $SOURCE_DIR from release $TAG_NAME"
rm -rf "$OLD_SRC"
OLD_SRC=""

install -d -m 0755 "$STATE_DIR"
STATE_TMP="$(mktemp "$STATE_DIR/.last-sync.XXXXXX")"
if ! python3 - "$STATE_TMP" "$REPO" "$TAG_NAME" "$RELEASE" "$SHA_ID" "$SHA_NAME" "$SHA_ASSET_SHA256" "$VERIFIED_DEBS_TSV" <<'PY'
import json
import sys

(state_path, repo, tag, requested, sha_id, sha_name, sha_hash, verified_path) = sys.argv[1:9]

assets = {
    sha_name: {
        "id": int(sha_id),
        "kind": "sha256sums",
        "name": sha_name,
        "sha256": sha_hash,
    }
}
packages = {}
with open(verified_path, encoding="utf-8") as fh:
    for raw in fh:
        raw = raw.rstrip("\n")
        if not raw:
            continue
        asset_id, name, canonical, sha256, pkg, version, arch = raw.split("\t")
        assets[name] = {
            "id": int(asset_id),
            "kind": "deb",
            "name": name,
            "canonical": canonical,
            "sha256": sha256,
            "package": pkg,
            "version": version,
            "architecture": arch,
        }
        packages[canonical] = {
            "asset": name,
            "sha256": sha256,
            "package": pkg,
            "version": version,
            "architecture": arch,
        }

state = {
    "schema_version": 2,
    "repository": repo,
    "tag": tag,
    "requested_release": requested,
    "assets": assets,
    "packages": packages,
}
with open(state_path, "w", encoding="utf-8") as out:
    json.dump(state, out, indent=2, sort_keys=True)
    out.write("\n")
PY
then
    rm -f "$STATE_TMP"
    STATE_TMP=""
    die "failed to write sync state"
fi
chmod 0644 "$STATE_TMP"
mv -f "$STATE_TMP" "$STATE_DIR/last-sync.json"
STATE_TMP=""
log "wrote sync state $STATE_DIR/last-sync.json"
log "sync complete: release $TAG_NAME processed for $REPO"
