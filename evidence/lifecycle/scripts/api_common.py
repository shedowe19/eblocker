import json, os, urllib.request, urllib.error, sys, time

BASE = os.environ.get("LC_BASE", "http://127.0.0.1:3000")
XFF = os.environ.get("LC_XFF", "10.0.2.50")

def req(method, path, data=None, token=None, headers=None, raw=False, timeout=120):
    h = {"X-Forwarded-For": XFF}
    if token:
        h["Authorization"] = "Bearer " + token
    body = None
    if data is not None:
        if isinstance(data, (bytes, bytearray)):
            body = bytes(data)
            h.setdefault("Content-Type", "application/octet-stream")
        else:
            body = json.dumps(data).encode()
            h.setdefault("Content-Type", "application/json")
    if headers:
        h.update(headers)
    r = urllib.request.Request(BASE + path, data=body, headers=h, method=method)
    start = time.monotonic()
    try:
        with urllib.request.urlopen(r, timeout=timeout) as resp:
            b = resp.read()
            dt = time.monotonic() - start
            if raw:
                return resp.status, dict(resp.headers), b, dt
            ct = resp.headers.get("Content-Type", "")
            if "json" in ct:
                try:
                    val = json.loads(b.decode())
                except Exception:
                    val = b.decode(errors="replace")
            else:
                val = b.decode(errors="replace")
            return resp.status, val, dt
    except urllib.error.HTTPError as e:
        b = e.read()
        dt = time.monotonic() - start
        if raw:
            return e.code, dict(e.headers), b, dt
        try:
            val = json.loads(b.decode())
        except Exception:
            val = b.decode(errors="replace")
        return e.code, val, dt

def read_secret(name):
    with open("/var/tmp/lc/" + name) as f:
        return f.read().strip()

def console_token(app="ADMINCONSOLE", password=None, xff=None):
    h = {}
    if xff:
        h["X-Forwarded-For"] = xff
    if password is None:
        st, body, dt = req("GET", f"/api/adminconsole/authentication/token/{app}", headers=h)
        if st != 200:
            raise RuntimeError(f"token {app} failed {st}: {body}")
        return body
    st, body, dt = req("POST", f"/api/adminconsole/authentication/login/{app}",
                       {"currentPassword": password}, headers=h)
    if st != 200:
        raise RuntimeError(f"login {app} failed {st}: {body}")
    return body
