import sys, json, base64, hashlib
sys.path.insert(0, "/var/tmp/lc")
from api_common import req, read_secret, console_token

def jwt_claims(tok):
    p = tok.split(".")[1]
    p += "=" * (-len(p) % 4)
    return json.loads(base64.urlsafe_b64decode(p))
def safe_jwt(resp):
    if not isinstance(resp, dict) or "token" not in resp: return resp
    out = {k: v for k, v in resp.items() if k != "token"}
    out["token_present"] = True
    out["claims"] = jwt_claims(resp["token"])
    return out

def redis(cmd):
    import subprocess
    return subprocess.check_output(["sudo", "-n", "redis-cli", "--raw"] + cmd, text=True).strip()

print("epoch_before", redis(["get","token_revocation_epoch"]), "pw_exists", redis(["exists","consolePassword"]))
base = console_token()
T0 = base["token"]
print("initial_token", safe_jwt(base))
st, body, dt = req("GET", "/api/adminconsole/devices", token=T0)
print("initial_token_devices", st, "devices_count", len(body) if isinstance(body,list) else body)
p1 = read_secret("p1")
st, body, dt = req("POST", "/api/adminconsole/authentication/enable", {"currentPassword": "", "newPassword": p1}, token=T0)
print("enable_p1", st, "time_s", round(dt,3), "body", body)
print("epoch_after_enable", redis(["get","token_revocation_epoch"]), "pw_exists", redis(["exists","consolePassword"]))
# old token invalid?
st, body, dt = req("GET", "/api/adminconsole/devices", token=T0)
print("old_token_after_enable", st, body)
# unauth token without password should now not allow auth routes
base2 = console_token()
print("token_after_enable_passwordRequired", base2.get("passwordRequired"))
st, body, dt = req("GET", "/api/adminconsole/devices", token=base2["token"])
print("unauthenticated_token_on_devices", st, body)
# login P1
st, body, dt = req("POST", "/api/adminconsole/authentication/login/ADMINCONSOLE", {"currentPassword": p1},
                   headers={"appContext": "ADMINCONSOLE"})
print("login_p1", st, "time_s", round(dt,3), safe_jwt(body) if st==200 else body)
T1 = body["token"]
# modify device
st, dev, dt = req("GET", "/api/adminconsole/devices/device:a1b2c3d4e5f7", token=T1)
print("get_device", st, dev.get("name"), dev.get("sslEnabled"), dev.get("filterAdsEnabled"))
dev["name"] = "Backup Marker Device"
dev["sslEnabled"] = False
dev["filterAdsEnabled"] = False
st, body, dt = req("PUT", "/api/adminconsole/devices/device:a1b2c3d4e5f7", dev, token=T1)
print("put_device", st, "body_type", type(body).__name__, "body", str(body)[:200])
st, dev2, dt = req("GET", "/api/adminconsole/devices/device:a1b2c3d4e5f7", token=T1)
print("get_device_after", st, dev2.get("name"), dev2.get("sslEnabled"), dev2.get("filterAdsEnabled"))
# export B1
st, body, dt = req("POST", "/api/configbackup/export", {"passwordRequired": True, "password": read_secret("k1")}, token=T1)
print("export_b1_status", st, "time_s", round(dt,3), "warnings", body.get("warnings"), "ref", body.get("configBackupReference",{}).get("fileReference"))
ref = body["configBackupReference"]["fileReference"]
st2, hdrs, data, dt2 = req("GET", "/api/configbackup/download/" + ref, token=T1, raw=True,
                           headers={"configBackupFileReference": ref})
print("download_b1", st2, "size", len(data), "sha256", hashlib.sha256(data).hexdigest())
if st2 == 200:
    open("/var/tmp/lc/b1.eblcfg", "wb").write(data)
# save token T1 claims only, and store token in memory only? For next script need token; store in file mode 600
open("/var/tmp/lc/t1.tok","w").write(T1)
