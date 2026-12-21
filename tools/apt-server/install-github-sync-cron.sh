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
# Install or update the cron job for tools/apt-server/sync-github-releases.sh
# (every 15 minutes as root). Optionally writes a non-secret config file with
# EBLOCKER_GITHUB_REPO. GITHUB_TOKEN is never written to the config or cron
# file; for private repositories keep it in /etc/eblocker-github-sync.env
# (mode 0600) or pass it via the environment.
#
# SPDX-License-Identifier: EUPL-1.2

set -euo pipefail
umask 022

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SYNC_SCRIPT="$SCRIPT_DIR/sync-github-releases.sh"

CRON_FILE="${EBLOCKER_GITHUB_SYNC_CRON_FILE:-/etc/cron.d/eblocker-github-sync}"
CONFIG_FILE="${EBLOCKER_GITHUB_SYNC_CONFIG:-/etc/eblocker-github-sync.conf}"
LOG_FILE="${EBLOCKER_GITHUB_SYNC_LOG_FILE:-/var/log/eblocker-github-sync.log}"
ENV_FILE="${EBLOCKER_GITHUB_SYNC_ENV:-/etc/eblocker-github-sync.env}"
DRY_RUN=0

log() {
    printf '[%s] [github-sync-cron] %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$*"
}

die() {
    printf '[%s] [github-sync-cron] ERROR: %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$*" >&2
    exit 1
}

usage() {
    cat <<EOF
Usage: $(basename "$0") [--dry-run] [--help]

Install /etc/cron.d/eblocker-github-sync to run sync-github-releases.sh every
15 minutes as root and append output to $LOG_FILE.

If EBLOCKER_GITHUB_REPO=owner/repo is set in the environment, also write a
mode 0600 config file at $CONFIG_FILE containing only EBLOCKER_GITHUB_REPO.
GITHUB_TOKEN is never written by this script; store it separately in
$ENV_FILE (mode 0600) or in the service environment.

Environment overrides (mainly for testing):
  EBLOCKER_GITHUB_SYNC_CRON_FILE   Cron file path (default: /etc/cron.d/eblocker-github-sync)
  EBLOCKER_GITHUB_SYNC_CONFIG      Config file path (default: /etc/eblocker-github-sync.conf)
  EBLOCKER_GITHUB_SYNC_LOG_FILE    Log file path (default: /var/log/eblocker-github-sync.log)
  EBLOCKER_GITHUB_SYNC_ENV         Secret env file path, documented only (default: /etc/eblocker-github-sync.env)
  EBLOCKER_APT_ARCH                APT architectures written to the config file
                                   (default: amd64 arm64; allowed: amd64, arm64)

Options:
  --dry-run   Print planned file contents without creating or changing files.
  --help      Show this help.
EOF
}

while (($# > 0)); do
    case "$1" in
        --dry-run)
            DRY_RUN=1
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            die "unknown argument: $1 (use --help)"
            ;;
    esac
    shift
done

[[ -x "$SYNC_SCRIPT" ]] || die "missing executable sync script: $SYNC_SCRIPT"
for path in "$SYNC_SCRIPT" "$CRON_FILE" "$CONFIG_FILE" "$LOG_FILE" "$ENV_FILE"; do
    if [[ "$path" =~ [[:space:][:cntrl:]] ]]; then
        die "path contains whitespace or control characters (not usable in cron): $path"
    fi
done

REPO="${EBLOCKER_GITHUB_REPO:-}"
if [[ -n "$REPO" ]]; then
    if [[ ! "$REPO" =~ ^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$ ]]; then
        die "invalid EBLOCKER_GITHUB_REPO '$REPO' (expected owner/repo)"
    fi
    if [[ "${REPO%%/*}" == "." || "${REPO%%/*}" == ".." || "${REPO#*/}" == "." || "${REPO#*/}" == ".." ]]; then
        die "invalid EBLOCKER_GITHUB_REPO '$REPO'"
    fi
fi
ARCH="${EBLOCKER_APT_ARCH:-amd64 arm64}"
ARCH="${ARCH#"${ARCH%%[![:space:]]*}"}"
ARCH="${ARCH%"${ARCH##*[![:space:]]}"}"
if [[ -z "$ARCH" || "$ARCH" =~ [[:cntrl:]] ]]; then
    die "invalid EBLOCKER_APT_ARCH '$ARCH' (expected space- or comma-separated amd64/arm64)"
fi
read -r -a ARCH_TOKENS <<< "${ARCH//,/ }"
((${#ARCH_TOKENS[@]} > 0)) || die "invalid EBLOCKER_APT_ARCH '$ARCH' (expected amd64/arm64)"
for arch_token in "${ARCH_TOKENS[@]}"; do
    case "$arch_token" in
        amd64|arm64) ;;
        *) die "invalid EBLOCKER_APT_ARCH '$ARCH' (unsupported architecture '$arch_token')" ;;
    esac
done

CRON_CONTENT="$(cat <<EOF
# Sync .deb release assets from GitHub into the local signed APT repository.
# Managed by tools/apt-server/install-github-sync-cron.sh; do not edit manually.
SHELL=/bin/bash
PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
EBLOCKER_GITHUB_SYNC_CONFIG=$CONFIG_FILE
EBLOCKER_GITHUB_SYNC_ENV=$ENV_FILE
*/15 * * * * root $SYNC_SCRIPT >> $LOG_FILE 2>&1
EOF
)"

CONFIG_CONTENT=""
if [[ -n "$REPO" ]]; then
    CONFIG_CONTENT="$(cat <<EOF
# eBlocker GitHub release sync configuration (managed by install-github-sync-cron.sh).
# Only non-secret settings belong here. Environment variables override this file.
EBLOCKER_GITHUB_REPO=$REPO
EBLOCKER_APT_ARCH=$ARCH
EOF
)"
fi

write_managed_file() {
    local path="$1"
    local mode="$2"
    local content="$3"
    local dir tmp
    dir="$(dirname "$path")"
    mkdir -p "$dir"
    tmp="$(mktemp "$dir/.$(basename "$path").tmp.XXXXXX")"
    if ! printf '%s\n' "$content" > "$tmp"; then
        rm -f "$tmp"
        die "failed to write temporary file for $path"
    fi
    chmod "$mode" "$tmp"
    if [[ -f "$path" ]] && cmp -s "$tmp" "$path"; then
        chmod "$mode" "$path"
        rm -f "$tmp"
        log "unchanged $path (mode $mode)"
    else
        if ! mv -f "$tmp" "$path"; then
            rm -f "$tmp"
            die "failed to install $path"
        fi
        chmod "$mode" "$path"
        log "installed $path (mode $mode)"
    fi
}

if [[ "$DRY_RUN" == "1" ]]; then
    log "DRY-RUN: would write $CRON_FILE (mode 0644):"
    printf '%s\n' "$CRON_CONTENT"
    if [[ -n "$CONFIG_CONTENT" ]]; then
        log "DRY-RUN: would write $CONFIG_FILE (mode 0600):"
        printf '%s\n' "$CONFIG_CONTENT"
    else
        log "DRY-RUN: EBLOCKER_GITHUB_REPO not set; would not write $CONFIG_FILE"
    fi
    if [[ -n "${GITHUB_TOKEN:-}" ]]; then
        log "DRY-RUN: GITHUB_TOKEN is set in the environment; it would not be written to any file"
    fi
    exit 0
fi

write_managed_file "$CRON_FILE" 0644 "$CRON_CONTENT"
if [[ -n "$CONFIG_CONTENT" ]]; then
    write_managed_file "$CONFIG_FILE" 0600 "$CONFIG_CONTENT"
elif [[ -f "$CONFIG_FILE" ]]; then
    log "keeping existing config $CONFIG_FILE (EBLOCKER_GITHUB_REPO not set)"
else
    log "note: EBLOCKER_GITHUB_REPO not set; create $CONFIG_FILE (mode 0600) with EBLOCKER_GITHUB_REPO=owner/repo or rerun with EBLOCKER_GITHUB_REPO=owner/repo"
fi

if [[ -n "${GITHUB_TOKEN:-}" ]]; then
    log "note: GITHUB_TOKEN was not written to any file; keep it in $ENV_FILE (mode 0600) or the service environment"
fi
log "installed cron schedule: every 15 minutes as root, log $LOG_FILE"
log "the sync script was not executed; check $CRON_FILE and $LOG_FILE after the next run"
