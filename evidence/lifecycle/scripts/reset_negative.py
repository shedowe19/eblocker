import sys, json, os, time, subprocess, base64
sys.path.insert(0, "/var/tmp/lc")
from api_common import req, read_secret

def redis(cmd):
    return subprocess.check_output(["sudo", "-n", "redis-cli", "--raw"] + cmd, text=True).strip()
def keys(pat):
    return sorted(subprocess.check_output(["sudo", "-n", "redis-cli", "--scan", "--pattern", pat], text=True).split())
def audit(label):
    print(label, "epoch=", redis(["get","token_revocation_epoch"]), "pw_exists=", redis(["exists","consolePassword"]),
          "reset_keys=", [k for k in keys("*") if "reset" in k.lower() or "password" in k.lower() and k != "consolePassword"],
          "autoupdate_keys=", {k: redis(["get", k]) for k in keys("*uto*")})
from api_common import console_token
def console_token_for_reset():
    return console_token("ADMINCONSOLE")
def login(pw, xff="10.0.2.50"):
    st, body, dt = req("POST", "/api/adminconsole/authentication/login/ADMINCONSOLE",
                       {"currentPassword": pw}, headers={"appContext":"ADMINCONSOLE","X-Forwarded-For":xff})
    return st, body, dt
def jwt_claims(tok):
    p = tok.split(".")[1]; p += "=" * (-len(p) % 4)
    return json.loads(base64.urlsafe_b64decode(p))

p1 = read_secret("p1")
st, body, dt = login(p1)
assert st == 200, (st, body)
tok = body["token"]
print("login_p1", st, "claims", jwt_claims(tok))
st, au, dt = req("GET", "/api/adminconsole/updates/autoupdate", token=tok)
print("autoupdate_initial", st, {"activated": au.get("automaticUpdatesActivated"), "allowed": au.get("automaticUpdatesAllowed")})
st, au, dt = req("POST", "/api/adminconsole/updates/automaticUpdatesStatus", {"automaticUpdatesActivated": True}, token=tok)
print("autoupdate_set_true", st, {"activated": au.get("automaticUpdatesActivated") if isinstance(au,dict) else au})
audit("before_initiate")
# no Authorization header
st, body, dt = req("POST", "/api/adminconsole/authentication/initiateReset", {})
print("initiate_no_auth_header", st, body)
# initial (password-unauthenticated) token from public token route
init = console_token_for_reset()
init_tok = init["token"]
print("initial_token_for_reset", {"passwordRequired": init.get("passwordRequired"), "claims": jwt_claims(init_tok)})
st, body, dt = req("POST", "/api/adminconsole/authentication/initiateReset", {}, token=init_tok)
print("initiate_status", st, "time_s", round(dt,3), "keys", sorted(body.keys()) if isinstance(body,dict) else body)
if st != 200:
    raise SystemExit("initiate failed")
if st == 200:
    tok_r = body["resetToken"]
    open("/var/tmp/lc/reset1.json","w").write(json.dumps(body))
    open("/var/tmp/lc/reset1.tok","w").write(tok_r)
    os.chmod("/var/tmp/lc/reset1.json", 0o600); os.chmod("/var/tmp/lc/reset1.tok", 0o600)
    print("initiate_fields", {"resetToken_len": len(tok_r), "validTill": body.get("validTill"),
          "shutdownGracePeriod": body.get("shutdownGracePeriod"), "autoUpdateActive": body.get("autoUpdateActive"),
          "bootId": body.get("bootId"), "bootId_matches_kernel": body.get("bootId") == open("/proc/sys/kernel/random/boot_id").read().strip()})
else:
    print("initiate_body", body)
st, au, dt = req("GET", "/api/adminconsole/updates/autoupdate", token=tok)
print("autoupdate_after_initiate", st, {"activated": au.get("automaticUpdatesActivated") if isinstance(au,dict) else au})
audit("after_initiate")
# execute before reboot must fail
st, body, dt = req("POST", "/api/adminconsole/authentication/executeReset", {"resetToken": tok_r}, token=init_tok)
print("execute_before_reboot", st, body)
# wrong token while initiated
st, body, dt = req("POST", "/api/adminconsole/authentication/executeReset", {"resetToken": "wrong" + "0"*8}, token=init_tok)
print("execute_wrong_token", st, body)
st, body, dt = req("POST", "/api/adminconsole/authentication/cancelReset", {"resetToken": "wrong" + "0"*8}, token=init_tok)
print("cancel_wrong_token", st, body)
audit("after_rejected_execute")
# cancel with correct token without reboot must succeed
st, body, dt = req("POST", "/api/adminconsole/authentication/cancelReset", {"resetToken": tok_r}, token=init_tok)
print("cancel_correct_token", st, "body", body)
st, au, dt = req("GET", "/api/adminconsole/updates/autoupdate", token=tok)
print("autoupdate_after_cancel", st, {"activated": au.get("automaticUpdatesActivated") if isinstance(au,dict) else au})
audit("after_cancel")
st, body, dt = req("POST", "/api/adminconsole/authentication/cancelReset", {"resetToken": tok_r}, token=init_tok)
print("cancel_replay", st, body)
# initiate second reset for restart + reboot flow
st, body, dt = req("POST", "/api/adminconsole/authentication/initiateReset", {}, token=init_tok)
print("initiate2_status", st, "time_s", round(dt,3))
tok2 = body["resetToken"]
open("/var/tmp/lc/reset2.tok","w").write(tok2); os.chmod("/var/tmp/lc/reset2.tok", 0o600)
open("/var/tmp/lc/tok_before_reset.tok","w").write(tok); os.chmod("/var/tmp/lc/tok_before_reset.tok", 0o600)
print("initiate2_fields", {"resetToken_len": len(tok2), "shutdownGracePeriod": body.get("shutdownGracePeriod"),
      "autoUpdateActive": body.get("autoUpdateActive"), "bootId": body.get("bootId")})
# restart icapserver only (no kernel reboot)
subprocess.check_call(["sudo", "-n", "systemctl", "restart", "icapserver"])
for i in range(60):
    try:
        import urllib.request
        with urllib.request.urlopen("http://127.0.0.1:3000/api/adminconsole/authentication/token/ADMINCONSOLE", timeout=2) as r:
            if r.status == 200: break
    except Exception:
        time.sleep(1)
time.sleep(3)
print("boot_id_after_service_restart", open("/proc/sys/kernel/random/boot_id").read().strip())
print("icapserver_active_after_restart", subprocess.check_output(["systemctl","is-active","icapserver"], text=True).strip())
st, body, dt = req("POST", "/api/adminconsole/authentication/executeReset", {"resetToken": tok2}, token=init_tok)
print("execute_after_service_restart_only", st, body)
audit("after_service_restart_reject")
st, body, dt = login(p1, xff="10.0.2.3")
print("login_p1_after_service_restart", st, "claims", jwt_claims(body["token"]) if st==200 else body)
