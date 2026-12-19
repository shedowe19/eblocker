import sys, json, base64
sys.path.insert(0, "/var/tmp/lc")
from api_common import req, read_secret
def jwt_claims(tok):
    p = tok.split(".")[1]; p += "=" * (-len(p) % 4)
    return json.loads(base64.urlsafe_b64decode(p))
def redis(cmd):
    import subprocess
    return subprocess.check_output(["sudo", "-n", "redis-cli", "--raw"] + cmd, text=True).strip()
print("boot_id", open("/proc/sys/kernel/random/boot_id").read().strip())
print("epoch", redis(["get","token_revocation_epoch"]), "pw_exists", redis(["exists","consolePassword"]))
T5 = open("/var/tmp/lc/t5.tok").read().strip()
p1, p2 = read_secret("p1"), read_secret("p2")
st, body, dt = req("GET", "/api/adminconsole/devices", token=T5)
print("token_tv5_before_reboot_on_devices_after_reboot", st, "count", len(body) if isinstance(body,list) else body)
st, body, dt = req("GET", "/api/adminconsole/devices/device:a1b2c3d4e5f7", token=T5)
print("device_after_reboot", st, body.get("name"), body.get("sslEnabled"), body.get("filterAdsEnabled"))
st, body, dt = req("GET", "/api/adminconsole/ssl/status", token=T5)
print("ssl_after_reboot", st, body)
st, body, dt = req("GET", "/api/adminconsole/setup/info", token=T5)
print("setup_info_after_reboot", st, body)
st, body, dt = req("GET", "/api/adminconsole/registration", token=T5)
print("registration_after_reboot", st, {k:body.get(k) for k in ["registrationState","deviceName","productInfo"]})
st, body, dt = req("POST", "/api/adminconsole/authentication/login/ADMINCONSOLE", {"currentPassword": p1}, headers={"appContext":"ADMINCONSOLE","X-Forwarded-For":"10.0.2.50"})
print("login_p1_after_reboot", st, "time_s", round(dt,3), {"claims": jwt_claims(body["token"]), "passwordRequired": body.get("passwordRequired")} if st==200 else body)
st, body, dt = req("POST", "/api/adminconsole/authentication/login/ADMINCONSOLE", {"currentPassword": p2}, headers={"appContext":"ADMINCONSOLE","X-Forwarded-For":"10.0.2.3"})
print("login_p2_after_reboot", st, body)
