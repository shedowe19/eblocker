#!/usr/bin/env python3
"""Configure an eBlocker VM's static LAN address through its own network API.

Uses the local FAMLFT license (no password) by default. If a console password
is set, pass --password or set EBLOCKER_ADMIN_PASSWORD; the script logs in via
/api/adminconsole/authentication/login/ADMINCONSOLE.

Example:
  configure-static-network.py --base https://10.0.17.90:3443 \
      --ip 10.0.17.90 --mask 255.255.255.0 --gateway 10.0.17.254
"""
import argparse
import json
import ssl
import sys
import urllib.error
import urllib.request


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="https://10.0.17.90:3443")
    ap.add_argument("--ip", default="10.0.17.90")
    ap.add_argument("--mask", default="255.255.255.0")
    ap.add_argument("--gateway", default="10.0.17.254")
    ap.add_argument("--dns", default=None, help="upstream resolver (default: gateway)")
    ap.add_argument("--password", default=None)
    args = ap.parse_args()
    base = args.base.rstrip("/")
    ctx = ssl._create_unverified_context()  # appliance cert may not be trusted yet

    def req(method, path, data=None, token=None):
        headers = {}
        if token:
            headers["Authorization"] = "Bearer " + token
        body = None
        if data is not None:
            body = json.dumps(data).encode()
            headers["Content-Type"] = "application/json"
        request = urllib.request.Request(base + path, data=body, headers=headers, method=method)
        try:
            with urllib.request.urlopen(request, timeout=30, context=ctx) as resp:
                raw = resp.read().decode()
                return resp.status, json.loads(raw) if raw else None
        except urllib.error.HTTPError as exc:
            return exc.code, exc.read().decode(errors="replace")

    password = args.password
    if password:
        status, token = req("POST", "/api/adminconsole/authentication/login/ADMINCONSOLE", {"currentPassword": password})
    else:
        status, token = req("GET", "/api/adminconsole/authentication/token/ADMINCONSOLE")
    if status != 200 or not isinstance(token, dict) or "token" not in token:
        print(f"login/token failed: {status} {token}", file=sys.stderr)
        return 1
    jwt = token["token"]
    status, cfg = req("GET", "/api/adminconsole/network", token=jwt)
    if status != 200:
        print(f"GET network failed: {status} {cfg}", file=sys.stderr)
        return 1
    cfg.update({
        "automatic": False,
        "expertMode": False,
        "dhcp": False,
        "ipAddress": args.ip,
        "networkMask": args.mask,
        "gateway": args.gateway,
        "nameServerPrimary": args.dns or args.gateway,
        "nameServerSecondary": None,
    })
    status, result = req("PUT", "/api/adminconsole/network", cfg, token=jwt)
    print("PUT network:", status, json.dumps(result)[:500])
    if status != 200:
        return 1
    if isinstance(result, dict) and result.get("rebootNecessary"):
        print("rebootNecessary=true -> reboot the VM (qm reboot <vmid> or systemctl reboot) to apply the static address")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
