#!/usr/bin/env bash
# Run INSIDE the eBlocker guest (e.g. through QGA/console) to switch the APT
# source to the local LAN IP reverse proxy and trust its local CA.
#
# The eblocker-lists package/apt sources are then fetched from
# https://10.0.17.138/eblocker without public DNS or OPNsense hairpin.
set -euo pipefail

APT_IP="${APT_IP:-10.0.17.138}"
APT_URL="${APT_URL:-https://${APT_IP}/eblocker}"
CA_SRC="${CA_SRC:-/tmp/eblocker-apt-lan-ca.crt}"
CA_DST="/usr/local/share/ca-certificates/eblocker-apt-lan-ca.crt"
LIST=/etc/apt/sources.list.d/eblocker-apt.list

[[ -s "$CA_SRC" ]] || { echo "CA certificate not found: $CA_SRC" >&2; exit 1; }
install -m 0644 "$CA_SRC" "$CA_DST"
update-ca-certificates >/dev/null

if [[ -f "$LIST" && ! -f "${LIST}.before-lan-ip" ]]; then
    cp -a "$LIST" "${LIST}.before-lan-ip"
fi
cat > "$LIST" <<LISTEOF
# eBlocker package repository via HTTPS reverse proxy on LAN IP ${APT_IP}.
# Direct LAN IP avoids DNS/hairpin via OPNsense. TLS certificate is signed by
# the local CA "eBlocker APT LAN CA 10.0.17.138" installed in the system trust store.
deb [signed-by=/etc/apt/keyrings/eblocker-apt.gpg] ${APT_URL} stable main
LISTEOF
chmod 0644 "$LIST"

curl -fsS --max-time 15 -o /dev/null "${APT_URL}/dists/stable/InRelease"
apt-get update
apt-cache policy eblocker-icapserver eblocker-lists | head -20
if apt-get --just-print dist-upgrade | grep -q '^Inst '; then
    echo "pending upgrades found (use the eBlocker update UI or apt-get dist-upgrade)"
fi
