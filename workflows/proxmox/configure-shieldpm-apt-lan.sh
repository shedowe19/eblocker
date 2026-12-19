#!/usr/bin/env bash
# Run on the Proxmox host: make ShieldPM (LXC) serve the eBlocker APT repository
# on https://10.0.17.138/eblocker with a local CA-signed certificate (IP SAN).
#
# This reproduces the deployment used by the eBlocker VM image:
#   - local CA "eBlocker APT LAN CA 10.0.17.138" + server cert/key in
#     /data/tls/eblocker-apt-lan/ inside the ShieldPM container
#   - dummy default cert/key replaced (clients connecting to an IP literal do
#     not send SNI); originals backed up under /root/shieldpm-apt-ip-backup-*
#   - /data/custom_nginx/http.conf proxies /eblocker/ to the local apt-server
#     (default 10.0.17.83:18090); the existing hostname proxy is untouched
#
# Environment:
#   SHIELDPM_CT       Proxmox LXC ID of ShieldPM (default 104)
#   APT_BACKEND       backend host:port (default 10.0.17.83:18090)
#   CA_OUT            optional path to copy ca.crt to the caller (default /tmp/eblocker-apt-lan-ca.crt)
set -euo pipefail

SHIELDPM_CT="${SHIELDPM_CT:-104}"
APT_BACKEND="${APT_BACKEND:-10.0.17.83:18090}"
CA_OUT="${CA_OUT:-/tmp/eblocker-apt-lan-ca.crt}"

command -v pct >/dev/null || { echo "must run on the Proxmox host (pct not found)" >&2; exit 1; }

cat > /tmp/setup-shieldpm-apt-ip.sh <<'SCRIPT'
#!/bin/bash
set -e
BK=/root/shieldpm-apt-ip-backup-$(date +%Y%m%d-%H%M%S)
mkdir -p "$BK"
cp -a /data/tls/dummycert.pem "$BK/dummycert.pem"
cp -a /data/tls/dummykey.pem "$BK/dummykey.pem"
cp -a /data/custom_nginx/http.conf "$BK/http.conf"
echo "backup: $BK"
mkdir -p /data/tls/eblocker-apt-lan
cd /data/tls/eblocker-apt-lan
if [ ! -f ca.crt ] || [ ! -f server.crt ]; then
  openssl genrsa -out ca.key 4096 2>/dev/null
  openssl req -x509 -new -nodes -key ca.key -sha256 -days 3650 \
    -subj "/CN=eBlocker APT LAN CA 10.0.17.138" \
    -addext "basicConstraints=critical,CA:TRUE" \
    -addext "keyUsage=critical,keyCertSign,cRLSign" -out ca.crt 2>/dev/null
  openssl genrsa -out server.key 2048 2>/dev/null
  openssl req -new -key server.key -subj "/CN=10.0.17.138" -out server.csr 2>/dev/null
  cat > ext.cnf <<'EXT'
basicConstraints=CA:FALSE
keyUsage=digitalSignature,keyEncipherment
extendedKeyUsage=serverAuth
subjectAltName=IP:10.0.17.138,DNS:apt-eblocker.clawsucht.eu
EXT
  openssl x509 -req -in server.csr -CA ca.crt -CAkey ca.key -CAcreateserial \
    -out server.crt -days 1825 -sha256 -extfile ext.cnf 2>/dev/null
  rm -f server.csr
fi
chmod 600 ca.key server.key
chmod 644 ca.crt server.crt
cp server.crt /data/tls/dummycert.pem
cp server.key /data/tls/dummykey.pem
chmod 600 /data/tls/dummykey.pem /data/tls/dummycert.pem
cat > /data/custom_nginx/http.conf <<CONF
# eBlocker APT repository on LAN IP 10.0.17.138 (local CA-signed cert, IP SAN).
server {
    listen 443 ssl;
    listen [::]:443 ssl;
    http2 on;
    server_name 10.0.17.138;
    ssl_certificate /data/tls/eblocker-apt-lan/server.crt;
    ssl_certificate_key /data/tls/eblocker-apt-lan/server.key;
    location /eblocker/ {
        proxy_pass http://__APT_BACKEND__;
        proxy_http_version 1.1;
        proxy_set_header Host \$host;
        proxy_set_header X-Real-IP \$remote_addr;
        proxy_set_header X-Forwarded-For \$proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto \$scheme;
    }
    location = /eblocker {
        return 301 /eblocker/;
    }
    location / {
        return 404;
    }
}
CONF
nginx -t
nginx -s reload
echo "reloaded"
SCRIPT

sed -i "s|__APT_BACKEND__|$APT_BACKEND|g" /tmp/setup-shieldpm-apt-ip.sh
pct push "$SHIELDPM_CT" /tmp/setup-shieldpm-apt-ip.sh /tmp/setup-shieldpm-apt-ip.sh
pct exec "$SHIELDPM_CT" -- bash /tmp/setup-shieldpm-apt-ip.sh
pct exec "$SHIELDPM_CT" -- sh -c 'ls -dt /root/shieldpm-apt-ip-backup-* | head -1'
pct exec "$SHIELDPM_CT" -- rm -f /tmp/setup-shieldpm-apt-ip.sh
rm -f /tmp/setup-shieldpm-apt-ip.sh
pct exec "$SHIELDPM_CT" -- sh -c 'base64 -w0 /data/tls/eblocker-apt-lan/ca.crt' | base64 -d > "$CA_OUT"
echo "CA written to $CA_OUT"
openssl x509 -in "$CA_OUT" -noout -subject -fingerprint -sha256
