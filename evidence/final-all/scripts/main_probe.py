#!/usr/bin/env python3
import base64
import hashlib
import json
import os
import glob
import subprocess
import time
import urllib.error
import urllib.request

BASE = "http://127.0.0.1:3000"
XFF = "10.0.2.50"


def sh(command):
    return subprocess.run(["sh", "-c", command], text=True, capture_output=True).stdout.strip()


def req(method, path, data=None, token=None, timeout=20):
    headers = {"X-Forwarded-For": XFF}
    if token:
        headers["Authorization"] = "Bearer " + token
    body = None
    if data is not None:
        body = json.dumps(data).encode()
        headers["Content-Type"] = "application/json"
    r = urllib.request.Request(BASE + path, data=body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(r, timeout=timeout) as resp:
            raw = resp.read()
            status = resp.status
    except urllib.error.HTTPError as e:
        raw = e.read()
        status = e.code
    try:
        value = json.loads(raw.decode()) if raw else None
    except Exception:
        value = raw.decode(errors="replace")
    return status, value


def curl_status(path):
    return sh("curl -sk --resolve eblocker.box:3443:127.0.0.1 -o /dev/null -w '%{http_code}' https://eblocker.box:3443" + path)


def http_status(path):
    return sh("curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:3000" + path)


def redis(*args):
    return sh("sudo -n redis-cli --raw " + " ".join(args)).strip()


def file_hashes(paths):
    out = []
    for pattern in paths:
        for path in sorted(glob.glob(pattern)):
            if os.path.isfile(path):
                out.append(sh("sudo -n sha256sum " + path))
            elif os.path.isdir(path):
                out.append("dir " + path)
    return out


def asset_hash():
    root = "/opt/eblocker-icap/htdocs"
    files = []
    for app in ["advice", "controlbar", "dashboard", "settings", "setup"]:
        base = os.path.join(root, app, "assets")
        if os.path.isdir(base):
            for name in sorted(os.listdir(base)):
                p = os.path.join(base, name)
                if os.path.isfile(p):
                    files.append(p)
    h = hashlib.sha256()
    listing = []
    for p in sorted(files):
        data = open(p, "rb").read()
        h.update(os.path.relpath(p, root).encode() + b"\0" + data + b"\0")
        listing.append((os.path.relpath(p, root), len(data)))
    return len(files), h.hexdigest(), listing


print("timestamp", time.strftime("%Y-%m-%dT%H:%M:%S%z"))
print("boot_id", open("/proc/sys/kernel/random/boot_id").read().strip())
print("uptime_s", int(float(open("/proc/uptime").read().split()[0])))
print("packages:")
print(sh("dpkg-query -W -f='${Package} ${Version} ${Status}\\n' eblocker-baseconfig eblocker-certificate-validator eblocker-coredns eblocker-icapserver eblocker-network-tools eblocker-squid eblocker-squid-common eblocker-ui 2>/dev/null"))
print("apt_policy:")
print(sh("apt-cache policy eblocker-baseconfig eblocker-certificate-validator eblocker-icapserver eblocker-ui 2>/dev/null"))
print("apt_source:")
print(sh("cat /etc/apt/sources.list.d/eblocker-apt.list 2>/dev/null"))
jars = sorted(glob.glob("/opt/eblocker-icap/lib/eblocker-icapserver_*.jar"))
print("jar_file:", jars[-1] if jars else "none")
print("jar_sha256:", sh("sudo -n sha256sum " + " ".join(jars)))
print("units:")
for unit in ["icapserver", "squid", "certvalidator", "redis-server", "eblocker-coredns", "arpread",
             "arpwrite", "tor@eblocker", "networking", "ssh"]:
    print(" ", unit, sh(f"systemctl is-active {unit}"), sh(f"systemctl show -p NRestarts --value {unit}"),
          sh(f"systemctl show -p ExecMainStatus --value {unit}"))
print("failed_units:", sh("systemctl --failed --no-legend").strip())
print("http_settings:", http_status("/settings/"))
print("http_setup:", http_status("/setup/"))
print("https_settings:", curl_status("/settings/"))
print("https_setup:", curl_status("/setup/"))
print("redis:", json.dumps({
    "dbsize": redis("dbsize"),
    "epoch": redis("get", "token_revocation_epoch"),
    "pw_exists": redis("exists", "consolePassword"),
    "product": redis("get", "ProductInfo:0"),
}))
print("hashes/perms:")
print(sh("sudo -n stat -c '%a %U:%G %s %n' /opt/eblocker-icap/keys/keystore-secrets.properties /opt/eblocker-icap/keys/jwt-signing.key /opt/eblocker-icap/keys/systemkey.properties /opt/eblocker-icap/keys/ssl /opt/eblocker-icap/keys/ssl/* 2>/dev/null"))
for line in file_hashes([
        "/opt/eblocker-icap/keys/keystore-secrets.properties",
        "/opt/eblocker-icap/keys/jwt-signing.key",
        "/opt/eblocker-icap/keys/systemkey.properties",
        "/opt/eblocker-icap/keys/ssl/*",
        "/opt/eblocker-icap/keys/license.*"]):
    print(line)
count, combined, listing = asset_hash()
print("htdocs_assets:")
print("count=" + str(count))
print("combined_sha256=" + combined)
for name, size in listing:
    print(name, size)
print("registration_properties_exists:", os.path.exists("/opt/eblocker-icap/registration/registration.properties"))
print("registration_properties:")
print(sh("sudo -n cat /opt/eblocker-icap/registration/registration.properties 2>/dev/null | sed -E 's/^(deviceCredentials|licenseCredentials|password|secret|key|.*[Ss]ecret|.*[Pp]assword|.*Credentials)=.*/\\1=<redacted>/'"))
st, tokresp = req("GET", "/api/adminconsole/authentication/token/ADMINCONSOLE")
token = tokresp.get("token") if isinstance(tokresp, dict) else None
claims = {}
if token:
    try:
        payload = token.split(".")[1]
        payload += "=" * (-len(payload) % 4)
        claims = json.loads(base64.urlsafe_b64decode(payload))
    except Exception:
        claims = {"decode": "failed"}
print("token_endpoint:", st, "passwordRequired=", tokresp.get("passwordRequired") if isinstance(tokresp, dict) else tokresp,
      "claims=", json.dumps(claims, sort_keys=True))
if token:
    def show(label, method, path, data=None):
        s, b = req(method, path, data, token)
        print(label, s, json.dumps(b, sort_keys=True)[:1500])
    show("setup_info:", "GET", "/api/adminconsole/setup/info")
    show("registration:", "GET", "/api/adminconsole/registration")
    show("ssl_status:", "GET", "/api/adminconsole/ssl/status")
    show("update_status:", "GET", "/api/adminconsole/updates/status")
    show("update_autoupdate:", "GET", "/api/adminconsole/updates/autoupdate")
    show("devices:", "GET", "/api/adminconsole/devices")
    s, b = req("GET", "/api/adminconsole/devices/device:a1b2c3d4e5f7", token=token)
    print("vm_test_device:", s, json.dumps(b, sort_keys=True))
else:
    print("no token available")
