#!/usr/bin/env python3
import base64
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request

BASE = "http://127.0.0.1:3000"
XFF = "10.0.2.50"


def run(*cmd, check=False):
    p = subprocess.run(cmd, text=True, capture_output=True)
    out = (p.stdout + p.stderr).strip()
    if check and p.returncode != 0:
        raise RuntimeError(f"{cmd}: {out}")
    return out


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
    start = time.monotonic()
    try:
        with urllib.request.urlopen(r, timeout=timeout) as resp:
            raw = resp.read()
            status = resp.status
    except urllib.error.HTTPError as e:
        raw = e.read()
        status = e.code
    except Exception as e:
        return 0, str(e), time.monotonic() - start
    try:
        value = json.loads(raw.decode()) if raw else None
    except Exception:
        value = raw.decode(errors="replace")
    return status, value, time.monotonic() - start


def identity_proc():
    return {
        "uptime_s": int(float(open("/proc/uptime").read().split()[0])),
        "boot_id": open("/proc/sys/kernel/random/boot_id").read().strip(),
    }


def redis(*args):
    return sh("sudo -n redis-cli --raw " + " ".join(args)).strip()


print("timestamp", time.strftime("%Y-%m-%dT%H:%M:%S%z"))
print("boot", json.dumps(identity_proc()))
print("packages:")
print(sh("dpkg-query -W -f='${Package} ${Version}\\n' eblocker-icapserver eblocker-certificate-validator eblocker-ui eblocker-baseconfig eblocker-squid eblocker-coredns eblocker-network-tools 2>/dev/null"))

print("units:")
for unit in ["icapserver", "squid", "certvalidator", "redis-server", "eblocker-coredns", "arpread",
             "arpwrite", "tor@eblocker", "networking", "ssh"]:
    print(" ", unit, sh(f"systemctl is-active {unit}"), sh(f"systemctl show -p NRestarts --value {unit}"))
print("failed_units:", sh("systemctl --failed --no-legend").strip())
print("icapserver_state:", sh("systemctl show -p ActiveState -p SubState -p NRestarts -p ExecMainStatus --value icapserver | tr '\\n' ' '"))
print("squid_state:", sh("systemctl show -p ActiveState -p SubState -p NRestarts -p ExecMainStatus --value squid | tr '\\n' ' '"))

print("redis:", json.dumps({
    "dbsize": redis("dbsize"),
    "epoch": redis("get", "token_revocation_epoch"),
    "pw_exists": redis("exists", "consolePassword"),
    "product": redis("get", "ProductInfo:0")[:160],
}))

print("files:")
print(sh("stat -c '%a %U:%G %s %n' /etc/resolv.conf /etc/network/interfaces /opt/eblocker-icap/keys/keystore-secrets.properties /opt/eblocker-icap/keys/ssl /opt/eblocker-icap/keys/ssl/* 2>&1"))
print("ssl_files:", sh("sudo -n ls -1 /opt/eblocker-icap/keys/ssl/ | tr '\\n' ' '"))
print("ssl_hashes:")
print(sh("sudo -n sha256sum /opt/eblocker-icap/keys/ssl/* 2>/dev/null"))
print("resolv_conf_content:")
print(sh("cat /etc/resolv.conf 2>&1"))
print("resolv_conf_icapd_readable:", sh("sudo -n -u icapd cat /etc/resolv.conf >/dev/null 2>&1 && echo yes || echo no"))
print("interfaces_sha:", sh("sha256sum /etc/network/interfaces | cut -d' ' -f1"))
print("dns_enabled_flag:", "yes" if os.path.exists("/opt/eblocker-icap/conf/eblocker/eblocker-dns.enabled") else "no")
print("squid_eblocker_conf:", "yes" if os.path.exists("/opt/eblocker-icap/network/squid-eblocker.conf") else "no")
print("registration_file:", "yes" if os.path.exists("/opt/eblocker-icap/registration/registration.properties") else "no")
print("systemkey_file:", "yes" if os.path.exists("/opt/eblocker-icap/keys/systemkey.properties") else "no")

# API state (use initial ADMINCONSOLE token; do not print token)
st, tokresp, _ = req("GET", "/api/adminconsole/authentication/token/ADMINCONSOLE")
token = tokresp.get("token") if isinstance(tokresp, dict) else None
print("token_endpoint:", st, "passwordRequired=", tokresp.get("passwordRequired") if isinstance(tokresp, dict) else tokresp)
if token:
    def show(label, method, path, data=None):
        s, b, _ = req(method, path, data, token)
        if isinstance(b, dict):
            if "login" in path or "token" in path:
                b = {k: v for k, v in b.items() if k != "token"}
        print(label, s, json.dumps(b, sort_keys=True)[:600])
    show("setup_info:", "GET", "/api/adminconsole/setup/info")
    show("registration:", "GET", "/api/adminconsole/registration")
    show("ssl_status:", "GET", "/api/adminconsole/ssl/status")
    show("devices:", "GET", "/api/adminconsole/devices")
    s, b, _ = req("GET", "/api/adminconsole/factoryreset")
    print("factoryreset_without_token:", s, json.dumps(b, sort_keys=True) if isinstance(b, dict) else b)
else:
    print("no token available")
