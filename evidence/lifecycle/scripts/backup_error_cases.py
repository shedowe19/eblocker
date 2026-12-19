import sys, json, zipfile, io, hashlib, copy
sys.path.insert(0, "/var/var/tmp/lc")
from api_common import req, read_secret

tok = open("/var/tmp/lc/t1.tok").read().strip()
k1 = read_secret("k1")
def upload(name, data):
    st, body, dt = req("PUT", "/api/configbackup/upload", data, token=tok)
    print(f"upload {name}: status={st} body={body if isinstance(body,dict) else str(body)[:200]}")
    return body.get("fileReference") if isinstance(body,dict) else None

def verify(label, ref, password=None, include=True):
    payload = {"fileReference": ref}
    if include:
        payload["password"] = password
    st, body, dt = req("POST", "/api/configbackup/verify", payload, token=tok)
    print(f"verify {label}: status={st} time_s={round(dt,3)} body={body if st!=200 else body}")
    return st, body

b1 = open("/var/tmp/lc/b1.eblcfg","rb").read()
# 1. baseline verify B1 with correct password (non-destructive)
ref_ok = upload("b1.eblcfg", b1)
if ref_ok:
    verify("b1 correct password", ref_ok, k1)
    verify("b1 wrong password", ref_ok, "wrong-" + "x"*8)
    verify("b1 no password", ref_ok, include=False)
    # wrong password import must not change state
    st, body, dt = req("POST", "/api/configbackup/import", {"fileReference": ref_ok, "password": "wrong-"+ "x"*8, "clientFileName": "b1.eblcfg"}, token=tok)
    print(f"import b1 wrong password: status={st} body={body}")

# 2. tampered users.json (plaintext, replace device name)
zin = zipfile.ZipFile(io.BytesIO(b1))
buf = io.BytesIO()
with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as zout:
    for info in zin.infolist():
        data = zin.read(info.filename)
        if info.filename == "eblocker-config/users.json":
            s = data.decode()
            print("tamper_original_contains_marker", "Backup Marker Device" in s)
            data = s.replace("Backup Marker Device", "Tampered Marker Device").encode()
        zout.writestr(info, data)
tampered = buf.getvalue()
ref_t = upload("b1-tampered-users.eblcfg", tampered)
if ref_t:
    verify("b1 tampered plaintext users.json (correct pw)", ref_t, k1)

# 3. garbage bytes
ref_g = upload("garbage.eblcfg", b"this is not a jar file at all\n")
if ref_g:
    verify("garbage file", ref_g, "x")
    st, body, dt = req("POST", "/api/configbackup/import", {"fileReference": ref_g, "password": "x", "clientFileName": "garbage.eblcfg"}, token=tok)
    print(f"import garbage: status={st} body={body}")

# 4. unsupported version jar: rewrite manifest with version 99
buf2 = io.BytesIO()
with zipfile.ZipFile(buf2, "w", zipfile.ZIP_DEFLATED) as zout:
    zout.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\neBlocker-Backup-Version: 99\r\nSchema-Version: 48\r\nPassword-Required: true\r\n\r\n")
    zout.writestr("eblocker-config/general.json", "{}")
ref_v = upload("version99.eblcfg", buf2.getvalue())
if ref_v:
    verify("unsupported version 99", ref_v, "x")

# 5. truncated b1 (corrupted zip)
ref_c = upload("b1-truncated.eblcfg", b1[:len(b1)//2])
if ref_c:
    verify("truncated b1", ref_c, k1)
    st, body, dt = req("POST", "/api/configbackup/import", {"fileReference": ref_c, "password": k1, "clientFileName": "b1-truncated.eblcfg"}, token=tok)
    print(f"import truncated: status={st} body={body}")

# 6. path traversal/invalid reference
for bad in ["../etc/passwd", "eblocker-config-evil.txt", ""]:
    st, body, dt = req("POST", "/api/configbackup/verify", {"fileReference": bad, "password": "x"}, token=tok)
    print(f"verify invalid reference {bad!r}: status={st} body={body}")
