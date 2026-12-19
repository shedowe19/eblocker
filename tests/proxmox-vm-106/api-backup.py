import json, ssl, urllib.request, urllib.error, hashlib, zipfile, io, os, sys
BASE = "https://10.0.17.90:3443"
ctx = ssl._create_unverified_context()
def req(method, path, data=None, token=None, headers=None, raw=False, timeout=120):
    h = {}
    if token: h["Authorization"] = "Bearer " + token
    body = None
    if data is not None:
        if isinstance(data, (bytes, bytearray)):
            body = bytes(data); h.setdefault("Content-Type", "application/octet-stream")
        else:
            body = json.dumps(data).encode(); h.setdefault("Content-Type", "application/json")
    if headers: h.update(headers)
    r = urllib.request.Request(BASE + path, data=body, headers=h, method=method)
    try:
        with urllib.request.urlopen(r, timeout=timeout, context=ctx) as resp:
            b = resp.read()
            if raw: return resp.status, dict(resp.headers), b
            ct = resp.headers.get("Content-Type", "")
            try: val = json.loads(b.decode())
            except Exception: val = b.decode(errors="replace")
            return resp.status, val
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode(errors="replace")
out = "/var/lib/eblocker-vm/evidence/proxmox-vm-106/backup"
st, tok = req("GET", "/api/adminconsole/authentication/token/ADMINCONSOLE")
print("token status", st, "token_len", len(tok.get("token", "")) if isinstance(tok, dict) else tok)
token = tok["token"]
PW = "TestBackupPass-2026!"
st, body = req("POST", "/api/configbackup/export", {"passwordRequired": True, "password": PW}, token=token)
print("export status", st, "body", json.dumps(body)[:300])
if st != 200:
    sys.exit(1)
ref = body["configBackupReference"]["fileReference"]
st2, hdrs, data = req("GET", "/api/configbackup/download/" + ref, token=token, raw=True, headers={"configBackupFileReference": ref})
print("download status", st2, "size", len(data), "sha256", hashlib.sha256(data).hexdigest(), "content_type", hdrs.get("Content-Type"))
open(os.path.join(out, "eblocker-backup-test.eblcfg"), "wb").write(data)
os.chmod(os.path.join(out, "eblocker-backup-test.eblcfg"), 0o600)
z = zipfile.ZipFile(io.BytesIO(data))
print("entries", len(z.namelist()), z.namelist())
if "META-INF/MANIFEST.MF" in z.namelist():
    print("manifest:\n" + z.read("META-INF/MANIFEST.MF").decode(errors="replace"))
res = {"tokenStatus": st, "exportStatus": st, "reference": ref, "downloadStatus": st2, "size": len(data), "sha256": hashlib.sha256(data).hexdigest(), "entries": z.namelist(), "manifest": z.read("META-INF/MANIFEST.MF").decode(errors="replace") if "META-INF/MANIFEST.MF" in z.namelist() else None, "warnings": body.get("warnings"), "passwordRequiredFlag": body.get("configBackupReference", {}).get("passwordRequired")}
open(os.path.join(out, "backup-export-result.json"), "w").write(json.dumps(res, indent=2))
