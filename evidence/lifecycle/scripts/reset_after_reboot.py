import sys, json, base64, subprocess
sys.path.insert(0, "/var/tmp/lc")
from api_common import req, read_secret, console_token
def redis(cmd):
    return subprocess.check_output(["sudo", "-n", "redis-cli", "--raw"] + cmd, text=True).strip()
def jwt_claims(tok):
    p = tok.split(".")[1]; p += "=" * (-len(p) % 4)
    return json.loads(base64.urlsafe_b64decode(p))
p1 = read_secret("p1")
tok2 = open("/var/tmp/lc/reset2.tok").read().strip()
t6 = open("/var/tmp/lc/tok_before_reset.tok").read().strip()
print("boot_id_after_reboot", open("/proc/sys/kernel/random/boot_id").read().strip())
print("before_execute epoch", redis(["get","token_revocation_epoch"]), "pw_exists", redis(["exists","consolePassword"]),
      "reset_key_exists", redis(["exists","PasswordResetToken"]), "autoupdate_active", redis(["get","autoupdate_active"]))
st, dev, dt = req("GET", "/api/adminconsole/devices/device:a1b2c3d4e5f7", token=t6)
print("pre_reboot_token_tv6_after_reboot", st, "device", dev.get("name") if st==200 else dev, "ips", dev.get("ipAddresses") if st==200 else None)
st, body, dt = req("POST", "/api/adminconsole/authentication/login/ADMINCONSOLE", {"currentPassword": p1},
                   headers={"appContext":"ADMINCONSOLE","X-Forwarded-For":"10.0.2.50"})
print("login_p1_after_reboot_before_reset", st, "claims", jwt_claims(body["token"]) if st==200 else body)
init = console_token("ADMINCONSOLE")
print("initial_token_before_reset", {"passwordRequired": init.get("passwordRequired"), "claims": jwt_claims(init["token"])})
# execute reset after real reboot
st, body, dt = req("POST", "/api/adminconsole/authentication/executeReset", {"resetToken": tok2}, token=init["token"],
                   headers={"X-Forwarded-For":"10.0.2.50"})
print("execute_after_real_reboot", st, "time_s", round(dt,3), "body", body)
print("after_execute epoch", redis(["get","token_revocation_epoch"]), "pw_exists", redis(["exists","consolePassword"]),
      "reset_key_exists", redis(["exists","PasswordResetToken"]), "autoupdate_active", redis(["get","autoupdate_active"]))
# old token tv=6 now revoked
st, body, dt = req("GET", "/api/adminconsole/devices", token=t6)
print("pre_reset_token_tv6_after_execute", st, body)
# new token without password
init2 = console_token("ADMINCONSOLE")
print("initial_token_after_reset", {"passwordRequired": init2.get("passwordRequired"), "claims": jwt_claims(init2["token"])})
st, body, dt = req("GET", "/api/adminconsole/devices", token=init2["token"])
print("new_token_devices", st, "count", len(body) if isinstance(body,list) else body)
st, body, dt = req("GET", "/api/adminconsole/setup/info", token=init2["token"])
print("setup_info_after_reset", st, body)
# replay
st, body, dt = req("POST", "/api/adminconsole/authentication/executeReset", {"resetToken": tok2}, token=init2["token"],
                   headers={"X-Forwarded-For":"10.0.2.50"})
print("execute_replay", st, body)
# login with old password after password removed
st, body, dt = req("POST", "/api/adminconsole/authentication/login/ADMINCONSOLE", {"currentPassword": p1},
                   headers={"appContext":"ADMINCONSOLE","X-Forwarded-For":"10.0.2.50"})
print("login_after_reset_password_disabled", st, {"passwordRequired": body.get("passwordRequired"), "claims": jwt_claims(body["token"])} if st==200 else body)
