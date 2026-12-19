import sys, json, base64
sys.path.insert(0, "/var/var/tmp/lc")
from api_common import req, read_secret

def jwt_claims(tok):
    p = tok.split(".")[1]; p += "=" * (-len(p) % 4)
    return json.loads(base64.urlsafe_b64decode(p))
def safe_jwt(resp):
    if not isinstance(resp, dict) or "token" not in resp: return resp
    out = {k: v for k, v in resp.items() if k != "token"}
    out["token_present"] = True; out["claims"] = jwt_claims(resp["token"])
    return out
def redis(cmd):
    import subprocess
    return subprocess.check_output(["sudo", "-n", "redis-cli", "--raw"] + cmd, text=True).strip()
def login(pw, xff="10.0.2.3"):
    st, body, dt = req("POST", "/api/adminconsole/authentication/login/ADMINCONSOLE",
                       {"currentPassword": pw}, headers={"appContext":"ADMINCONSOLE", "X-Forwarded-For": xff})
    return st, body, dt

tok = open("/var/tmp/lc/t1.tok").read().strip()
p1, p2 = read_secret("p1"), read_secret("p2")
print("start epoch", redis(["get","token_revocation_epoch"]), "pw_exists", redis(["exists","consolePassword"]))
# change password P1 -> P2
st, body, dt = req("POST", "/api/adminconsole/authentication/enable",
                   {"currentPassword": p1, "newPassword": p2}, token=tok)
print("enable_p2", st, "time_s", round(dt,3), "body", body)
print("epoch_after_p2", redis(["get","token_revocation_epoch"]))
st, body, dt = req("GET", "/api/adminconsole/devices", token=tok)
print("old_token_tv3_after_p2", st, body)
st, body, dt = login(p2, xff="10.0.2.3")
print("login_p2", st, "time_s", round(dt,3), safe_jwt(body) if st==200 else body)
T2 = body["token"]
# modify device name after backup
st, dev, dt = req("GET", "/api/adminconsole/devices/device:a1b2c3d4e5f7", token=T2)
dev["name"] = "Changed After Backup"
st, body, dt = req("PUT", "/api/adminconsole/devices/device:a1b2c3d4e5f7", dev, token=T2)
print("device_changed", st)
st, dev2, dt = req("GET", "/api/adminconsole/devices/device:a1b2c3d4e5f7", token=T2)
print("device_before_restore", dev2.get("name"), dev2.get("sslEnabled"), dev2.get("filterAdsEnabled"))
# upload and import B1 with K1
with open("/var/tmp/lc/b1.eblcfg","rb") as f:
    data = f.read()
st, body, dt = req("PUT", "/api/configbackup/upload", data, token=T2)
print("upload_b1", st, body)
ref = body["fileReference"]
st, body, dt = req("POST", "/api/configbackup/import",
                   {"fileReference": ref, "password": read_secret("k1"), "clientFileName": "b1.eblcfg"}, token=T2)
print("import_b1", st, "time_s", round(dt,3), "body", body)
print("epoch_after_restore", redis(["get","token_revocation_epoch"]), "pw_exists", redis(["exists","consolePassword"]))
st, body, dt = req("GET", "/api/adminconsole/devices", token=T2)
print("old_token_tv4_after_restore", st, body)
st, body, dt = login(p2, xff="10.0.2.3")
print("login_p2_after_restore", st, body)
st, body, dt = login(p1, xff="10.0.2.50")
print("login_p1_after_restore", st, "time_s", round(dt,3), safe_jwt(body) if st==200 else body)
T5 = body["token"]
open("/var/tmp/lc/t5.tok","w").write(T5)
st, dev3, dt = req("GET", "/api/adminconsole/devices/device:a1b2c3d4e5f7", token=T5)
print("device_after_restore", st, dev3.get("name"), dev3.get("sslEnabled"), dev3.get("filterAdsEnabled"))
st, body, dt = req("GET", "/api/adminconsole/ssl/status", token=T5)
print("ssl_status_after_restore", st, body)
st, body, dt = req("GET", "/api/adminconsole/setup/info", token=T5)
print("setup_info_after_restore", st, body)
st, body, dt = req("GET", "/api/adminconsole/registration", token=T5)
print("registration_after_restore", st, {k:body.get(k) for k in ["registrationState","deviceName","licenseType","productInfo"]})
