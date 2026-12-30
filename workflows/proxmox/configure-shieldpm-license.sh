#!/usr/bin/env bash
# Run on the Proxmox host: make ShieldPM (LXC 104) proxy /license/ to the
# Developer Mode license service on the APT host.
#
# The script runs inside ShieldPM via pct exec and:
#   - finds the nginx server blocks for the LAN IP vhost (10.0.17.138) and the
#     apt-eblocker.clawsucht.eu hostname vhost,
#   - backs up the affected vhost config files under
#     /root/shieldpm-license-backup-*,
#   - inserts a location /license/ block (idempotent: an existing
#     location /license/ block in a matching server block is kept),
#   - runs nginx -t and reloads nginx; on a failed test the backups are
#     restored and nginx is not reloaded.
#
# Environment:
#   SHIELDPM_CT       Proxmox LXC ID of ShieldPM (default 104)
#   LICENSE_BACKEND   backend host:port (default 10.0.17.83:18091)
#   LICENSE_LAN_IP    LAN IP server_name (default 10.0.17.138)
#   LICENSE_HOSTNAME  hostname server_name (default apt-eblocker.clawsucht.eu)
set -euo pipefail

SHIELDPM_CT="${SHIELDPM_CT:-104}"
LICENSE_BACKEND="${LICENSE_BACKEND:-10.0.17.83:18091}"
LICENSE_LAN_IP="${LICENSE_LAN_IP:-10.0.17.138}"
LICENSE_HOSTNAME="${LICENSE_HOSTNAME:-apt-eblocker.clawsucht.eu}"

command -v pct >/dev/null || { echo "must run on the Proxmox host (pct not found)" >&2; exit 1; }
for value in "$LICENSE_BACKEND" "$LICENSE_LAN_IP" "$LICENSE_HOSTNAME"; do
  if [[ -z "$value" || "$value" == *"|"* || "$value" == *[[:space:]]* ]]; then
    echo "invalid value: $value" >&2
    exit 1
  fi
done

cat > /tmp/setup-shieldpm-license.sh <<'SCRIPT'
#!/bin/bash
set -euo pipefail

LICENSE_BACKEND="__LICENSE_BACKEND__"
LICENSE_LAN_IP="__LICENSE_LAN_IP__"
LICENSE_HOSTNAME="__LICENSE_HOSTNAME__"

BK="/root/shieldpm-license-backup-$(date +%Y%m%d-%H%M%S)"
mkdir -p "$BK"
echo "backup directory: $BK"

BLOCK_FILE="$(mktemp /tmp/license-location.XXXXXX)"
TMP_FILE=""
cleanup() {
  rm -f "$BLOCK_FILE"
  if [ -n "$TMP_FILE" ]; then
    rm -f "$TMP_FILE"
  fi
}
trap cleanup EXIT

cat > "$BLOCK_FILE" <<'BLOCK'
    location /license/ {
        proxy_pass http://__LICENSE_BACKEND__;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
    }
BLOCK
sed -i "s|__LICENSE_BACKEND__|${LICENSE_BACKEND}|g" "$BLOCK_FILE"

list_vhost_files() {
  find /data/custom_nginx /data/nginx /etc/nginx -type f \( -name '*.conf' -o -name 'http.conf' \) 2>/dev/null | sort -u
}

file_has_server_name() {
  local file="$1" target="$2"
  awk -v target="$target" '
    /^[[:space:]]*server_name[[:space:]]/ {
      line = $0
      sub(/#.*/, "", line)
      gsub(/;/, " ", line)
      n = split(line, parts, /[[:space:]]+/)
      for (i = 1; i <= n; i++) {
        if (parts[i] == target) { found = 1; exit }
      }
    }
    END { exit(found ? 0 : 1) }
  ' "$file"
}

insert_license_location() {
  local file="$1" out="$2"
  awk -v file="$file" -v blockfile="$BLOCK_FILE" -v target1="$LICENSE_LAN_IP" -v target2="$LICENSE_HOSTNAME" '
    BEGIN {
      while ((getline l < blockfile) > 0) block = block l ORS
      close(blockfile)
      n = 0
      while ((getline l < file) > 0) { n++; lines[n] = l }
      close(file)
      i = 1
      while (i <= n) {
        if (lines[i] ~ /^[[:space:]]*server[[:space:]]*\{/) {
          d = 0
          j = i
          while (j <= n) {
            l = lines[j]
            d += gsub(/\{/, "{", l) - gsub(/\}/, "}", l)
            if (d <= 0) break
            j++
          }
          end = j
          if (end > n) end = n
          matched = 0
          hasloc = 0
          dd = 0
          for (k = i; k <= end; k++) {
            l = lines[k]
            if (dd == 1) {
              if (l ~ /^[[:space:]]*server_name[[:space:]]/) {
                t = l
                sub(/#.*/, "", t)
                gsub(/;/, " ", t)
                m = split(t, parts, /[[:space:]]+/)
                for (p = 1; p <= m; p++) {
                  if (parts[p] == target1 || parts[p] == target2) matched = 1
                }
              }
              if (l ~ /^[[:space:]]*location[[:space:]]+(\^~[[:space:]]+)?\/license\/?([[:space:]]|\{|$)/) hasloc = 1
            }
            dd += gsub(/\{/, "{", l) - gsub(/\}/, "}", l)
          }
          if (matched && !hasloc) {
            for (k = i; k < end; k++) print lines[k]
            print block
            print lines[end]
          } else {
            for (k = i; k <= end; k++) print lines[k]
          }
          i = end + 1
          continue
        }
        print lines[i]
        i++
      }
    }
  ' > "$out"
}

ALL_FILES=()
found_lan=0
found_hostname=0
while IFS= read -r f; do
  [ -n "$f" ] || continue
  if file_has_server_name "$f" "$LICENSE_LAN_IP"; then
    found_lan=1
    ALL_FILES+=("$f")
  fi
  if file_has_server_name "$f" "$LICENSE_HOSTNAME"; then
    found_hostname=1
    ALL_FILES+=("$f")
  fi
done < <(list_vhost_files)

if [ "$found_lan" != "1" ]; then
  echo "no nginx vhost found with server_name $LICENSE_LAN_IP" >&2
  exit 1
fi
if [ "$found_hostname" != "1" ]; then
  echo "no nginx vhost found with server_name $LICENSE_HOSTNAME" >&2
  exit 1
fi

mapfile -t UNIQUE_FILES < <(printf '%s\n' "${ALL_FILES[@]}" | awk 'NF && !seen[$0]++')

UPDATED_FILES=()
for f in "${UNIQUE_FILES[@]}"; do
  TMP_FILE="$(mktemp /tmp/license-vhost.XXXXXX)"
  insert_license_location "$f" "$TMP_FILE"
  if cmp -s "$TMP_FILE" "$f"; then
    echo "already configured: $f"
    rm -f "$TMP_FILE"
    TMP_FILE=""
    continue
  fi

  dest="$BK$f"
  mkdir -p "$(dirname "$dest")"
  cp -a "$f" "$dest"
  cat "$TMP_FILE" > "$f"
  rm -f "$TMP_FILE"
  TMP_FILE=""
  UPDATED_FILES+=("$f")
  echo "updated: $f (backup: $dest)"
done

if ! nginx -t; then
  echo "nginx -t failed; restoring backups from $BK" >&2
  for f in "${UPDATED_FILES[@]}"; do
    cp -a "$BK$f" "$f"
  done
  exit 1
fi

nginx -s reload
echo "nginx reloaded"
for f in "${UPDATED_FILES[@]}"; do
  echo "--- $f"
  grep -n -A8 "location /license/" "$f"
done
SCRIPT

sed -i "s|__LICENSE_BACKEND__|$LICENSE_BACKEND|g; s|__LICENSE_LAN_IP__|$LICENSE_LAN_IP|g; s|__LICENSE_HOSTNAME__|$LICENSE_HOSTNAME|g" /tmp/setup-shieldpm-license.sh
pct push "$SHIELDPM_CT" /tmp/setup-shieldpm-license.sh /tmp/setup-shieldpm-license.sh
pct exec "$SHIELDPM_CT" -- bash /tmp/setup-shieldpm-license.sh
pct exec "$SHIELDPM_CT" -- rm -f /tmp/setup-shieldpm-license.sh
rm -f /tmp/setup-shieldpm-license.sh
pct exec "$SHIELDPM_CT" -- sh -c 'ls -dt /root/shieldpm-license-backup-* | head -1'
