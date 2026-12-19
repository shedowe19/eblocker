#!/usr/bin/env python3
import socket
import subprocess
import sys
import time
import urllib.request
from datetime import datetime

SSH_PORT = int(sys.argv[1])
HTTP_PORT = int(sys.argv[2])
SSH_KEY = sys.argv[3]
KNOWN = sys.argv[4]
OUT = sys.argv[5]
PRE_BOOT = sys.argv[6]
TIMEOUT = int(sys.argv[7]) if len(sys.argv) > 7 else 600

ssh_opts = [
    "ssh", "-i", SSH_KEY, "-p", str(SSH_PORT), "-o", "BatchMode=yes",
    "-o", "StrictHostKeyChecking=accept-new", "-o", f"UserKnownHostsFile={KNOWN}",
    "-o", "ConnectTimeout=2", "eblocker@127.0.0.1",
]


def now():
    return time.time()


def ts(t=None):
    return datetime.fromtimestamp(t or now()).isoformat(timespec="milliseconds")


def ssh_boot_id():
    try:
        p = subprocess.run(ssh_opts + ["cat /proc/sys/kernel/random/boot_id"], text=True, capture_output=True, timeout=4)
        if p.returncode == 0 and p.stdout.strip():
            return p.stdout.strip(), None
        return None, (p.stderr or "").strip()[:120]
    except Exception as e:
        return None, str(e)[:120]


def http_code():
    try:
        with urllib.request.urlopen(f"http://127.0.0.1:{HTTP_PORT}/settings/", timeout=2) as r:
            return r.status
    except Exception as e:
        return f"ERR:{type(e).__name__}"


def tcp_open():
    try:
        with socket.create_connection(("127.0.0.1", SSH_PORT), timeout=1):
            return True
    except Exception:
        return False


start = now()
print(f"watch start {ts(start)} pre_boot_id={PRE_BOOT} timeout={TIMEOUT}s", flush=True)
last_http = None
last_tcp = None
last_boot = None
down_started = None
down_detail = None
boot_changed = False
reboot_done = None
seen_down = False
result = {"ok": False, "reason": "timeout"}

while now() - start < TIMEOUT:
    t = now()
    code = http_code()
    tcp = tcp_open()
    boot = None
    boot_err = None
    if tcp:
        boot, boot_err = ssh_boot_id()
    if code != last_http or tcp != last_tcp or (boot is not None and boot != last_boot):
        print(f"{ts(t)} http={code} tcp={tcp} boot={boot} err={boot_err}", flush=True)
        if last_http is None and code == 200:
            pass
        if (not tcp or not isinstance(code, int) or code != 200) and down_started is None:
            down_started = t
            down_detail = f"http={code} tcp={tcp}"
            seen_down = True
            print(f"{ts(t)} DOWN_STARTED {down_detail}", flush=True)
        last_http = code
        last_tcp = tcp
        last_boot = boot
    if boot is not None and boot != PRE_BOOT:
        if not boot_changed:
            boot_changed = True
            print(f"{ts(t)} NEW_BOOT_DETECTED {boot} (was {PRE_BOOT})", flush=True)
    if seen_down and boot_changed and isinstance(code, int) and code == 200 and tcp and boot != PRE_BOOT:
        reboot_done = t
        duration = reboot_done - down_started if down_started else None
        result = {
            "ok": True,
            "preBootId": PRE_BOOT,
            "newBootId": boot,
            "downStartedAt": ts(down_started) if down_started else None,
            "downDetail": down_detail,
            "rebootDoneAt": ts(reboot_done),
            "downtimeSeconds": round(duration, 2) if duration is not None else None,
            "totalSeconds": round(reboot_done - start, 2),
        }
        print(f"{ts(t)} REBOOT_DONE downtime={duration:.2f}s total={reboot_done - start:.2f}s", flush=True)
        break
    time.sleep(0.4)

if not result["ok"]:
    result = {
        "ok": False,
        "reason": "timeout",
        "preBootId": PRE_BOOT,
        "downStartedAt": ts(down_started) if down_started else None,
        "downDetail": down_detail,
        "seenDown": seen_down,
        "bootChanged": boot_changed,
        "lastHttp": last_http,
        "lastTcp": last_tcp,
        "lastBoot": last_boot,
        "elapsedSeconds": round(now() - start, 2),
    }
with open(OUT, "w") as f:
    import json
    json.dump(result, f, indent=2, sort_keys=True)
print("WATCH_RESULT " + __import__("json").dumps(result, sort_keys=True), flush=True)
sys.exit(0 if result["ok"] else 1)
