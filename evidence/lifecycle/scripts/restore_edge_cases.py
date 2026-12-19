import sys, json, base64, zipfile, io
sys.path.insert(0, "/var/tmp/lc")
from api_common import req, read_secret

def jwt_claims(tok):
    p = tok.split(".")[1]; p += "=" * (-len(p) % 4)
    return json.loads(base64.urlsafe_b64decode(p))
def redis(cmd):
    import subprocess
    return subprocess.check_output(["sudo", "-n", "redis-cli", "--raw"] + cmd, text=True).strip()
def login(pw, xff="10.0.2.50"):
    st, body, dt = req("POST", "/api/adminconsole/authentication/login/ADMINCONSOLE",
                       {"currentPassword": pw}, headers={"appContext":"ADMINCONSOLE","X-Forwarded-For":xff})
    return st, body, dt
def state(token, label):
    st, body, dt = req("GET", "/api/adminconsole/devices/device:a1b2c3d4e5f7", token=token)
    d = body if st==200 else {}
    print(label, "device=", st, d.get("name"), d.get("sslEnabled"), d.get("filterAdsEnabled"),
          "epoch=", redis(["get","token_revocation_epoch"]), "pw_exists=", redis(["exists","consolePassword"]))
    return st, d

p1, k1, k0 = read_secret("p1"), read_secret("k1"), read_secret("k0")
T5 = open("/var/tmp/lc/t5.tok").read().strip()
# build tampered B1 again from b1 and upload
b1 = open("/var/tmp/lc/b1.eblcfg","rb").read()
zin = zipfile.ZipFile(io.BytesIO(b1))
buf = io.BytesIO()
with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as zout:
    for info in zin.infolist():
        data = zin.read(info.filename)
        if info.filename == "eblocker-config/users.json":
            data = data.decode().replace("Backup Marker Device", "Tampered Marker Device").encode()
        zout.writestr(info, data)
tampered = buf.getvalue()
st, body, dt = req("PUT", "/api/configbackup/upload", tampered, token=T5)
print("upload_tampered", st, body)
ref_t = body["fileReference"]
st, body, dt = req("POST", "/api/configbackup/import", {"fileReference": ref_t, "password": k1, "clientFileName": "b1-tampered-users.eblcfg"}, token=T5)
print("import_tampered", st, "time_s", round(dt,3), "body", body)
print("epoch_after_tampered_import", redis(["get","token_revocation_epoch"]))
st, body, dt = req("GET", "/api/adminconsole/devices", token=T5)
print("old_token_tv5_after_tampered_import", st, body)
state(T5, "state_after_tampered_import_with_old_token_expected_fail")
st, body, dt = login(p1)
print("login_p1_after_tampered", st, "time_s", round(dt,3), jwt_claims(body["token"]) if st==200 else body)
T6 = body["token"]
state(T6, "state_after_tampered_import")
# restore B0 with K0 (taken before password was set)
st, body, dt = req("PUT", "/api/configbackup/upload", open("/var/tmp/lc/b0.eblcfg","rb").read(), token=T6)
print("upload_b0", st, body)
ref0 = body["fileReference"]
st, body, dt = req("POST", "/api/configbackup/import", {"fileReference": ref0, "password": k0, "clientFileName": "b0.eblcfg"}, token=T6)
print("import_b0", st, "time_s", round(dt,3), "body", body)
state(T6, "state_after_b0_restore")
st, body, dt = req("GET", "/api/adminconsole/devices", token=T6)
print("old_token_tv6_still_valid_after_b0", st, "count", len(body) if isinstance(body,list) else body)
st, body, dt = login(p1, xff="10.0.2.3")
print("login_p1_after_b0", st, "time_s", round(dt,3), jwt_claims(body["token"]) if st==200 else body)
st, body, dt = req("GET", "/api/adminconsole/ssl/status", token=T6)
print("ssl_after_b0", st, body)
# import B1 without password
st, body, dt = req("PUT", "/api/configbackup/upload", b1, token=T6)
print("upload_b1_again", st, body)
ref1 = body["fileReference"]
st, body, dt = req("POST", "/api/configbackup/import", {"fileReference": ref1, "clientFileName": "b1.eblcfg"}, token=T6)
print("import_b1_no_password", st, "time_s", round(dt,3), "body", body)
state(T6, "state_after_b1_nopassword_import")
st, body, dt = req("GET", "/api/adminconsole/devices", token=T6)
print("old_token_tv6_still_valid_after_b1_nopass", st, "count", len(body) if isinstance(body,list) else body)
st, body, dt = req("GET", "/api/adminconsole/ssl/status", token=T6)
print("ssl_after_b1_nopass", st, body)
