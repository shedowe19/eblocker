import sys, json, base64, subprocess, time
sys.path.insert(0, "/var/tmp/lc")
from api_common import req, read_secret, console_token
def redis(cmd):
    return subprocess.check_output(["sudo", "-n", "redis-cli", "--raw"] + cmd, text=True).strip()
def jwt_claims(tok):
    p = tok.split(".")[1]; p += "=" * (-len(p) % 4)
    return json.loads(base64.urlsafe_b64decode(p))
init = console_token("ADMINCONSOLE")
print("pre epoch", redis(["get","token_revocation_epoch"]), "pw_exists", redis(["exists","consolePassword"]),
      {"passwordRequired": init.get("passwordRequired"), "tv": jwt_claims(init["token"])["tv"]})
p3 = read_secret("p3")
st, body, dt = req("POST", "/api/adminconsole/authentication/enable", {"currentPassword":"","newPassword":p3}, token=init["token"], headers={"X-Forwarded-For":"10.0.2.50"})
print("enable_p3_from_disabled", st, "time_s", round(dt,4), "body", body)
print("post epoch", redis(["get","token_revocation_epoch"]), "pw_exists", redis(["exists","consolePassword"]))
