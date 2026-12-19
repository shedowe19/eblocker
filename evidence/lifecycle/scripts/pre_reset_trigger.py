import sys, json, base64, subprocess, os, time
sys.path.insert(0, "/var/tmp/lc")
from api_common import req, read_secret, console_token
def redis(cmd):
    return subprocess.check_output(["sudo", "-n", "redis-cli", "--raw"] + cmd, text=True).strip()
def sh(cmd):
    p = subprocess.run(cmd, shell=True, text=True, capture_output=True)
    return (p.stdout + p.stderr).strip()
def jwt_claims(tok):
    p = tok.split(".")[1]; p += "=" * (-len(p) % 4)
    return json.loads(base64.urlsafe_b64decode(p))
p3 = read_secret("p3")
print("nproc", os.cpu_count(), "boot_id", open("/proc/sys/kernel/random/boot_id").read().strip())
st, body, dt = req("POST", "/api/adminconsole/authentication/login/ADMINCONSOLE", {"currentPassword": p3},
                   headers={"appContext":"ADMINCONSOLE","X-Forwarded-For":"10.0.2.50"})
print("login_p3", st, "ms", round(dt*1000,1), "claims", jwt_claims(body["token"]) if st==200 else body)
tok = body["token"]
print("redis", {"dbsize": redis(["dbsize"]), "epoch": redis(["get","token_revocation_epoch"]),
      "pw_exists": redis(["exists","consolePassword"]), "product": redis(["get","ProductInfo:0"])[:120],
      "autoupdate_active": redis(["get","autoupdate_active"])})
print("files_pre", {
  "registration": sh("sudo -n stat -c '%s %n' /opt/eblocker-icap/registration/registration.properties"),
  "ssl_files": sh("sudo -n ls -1 /opt/eblocker-icap/keys/ssl/ | tr '\\n' ' '"),
  "systemkey": sh("sudo -n stat -c '%s' /opt/eblocker-icap/keys/systemkey.properties"),
  "license": sh("sudo -n ls /opt/eblocker-icap/keys/license.cert /opt/eblocker-icap/keys/license.key | wc -l"),
  "filter_files": sh("sudo -n ls -1 /opt/eblocker-icap/conf/filter | wc -l"),
  "dns_enabled_flag": sh("sudo -n test -f /opt/eblocker-icap/conf/eblocker/eblocker-dns.enabled && echo yes || echo no"),
  "sslclients": sh("sudo -n cat /etc/squid/sslclients | tr '\\n' ' '"),
  "interfaces_sha": sh("sha256sum /etc/network/interfaces | cut -d' ' -f1"),
  "log_files": sh("sudo -n find /var/log -type f | wc -l"),
  "stats_db": sh("sudo -n ls /var/cache/eblocker-icap/stats.db* 2>/dev/null | wc -l"),
})
print("interfaces_pre:\n" + sh("cat /etc/network/interfaces"))
st, body, dt = req("GET", "/api/adminconsole/factoryreset")
print("factoryreset_without_token", st, body)
t5 = open("/var/tmp/lc/t5.tok").read().strip()
st, body, dt = req("GET", "/api/adminconsole/factoryreset", token=t5)
print("factoryreset_stale_token_tv5", st, body)
st, body, dt = req("GET", "/api/adminconsole/factoryreset", token=tok)
print("factoryreset_trigger", st, "time_s", round(dt,3), "body", body)
open("/var/tmp/lc/reset_trigger_time.txt","w").write(str(time.time()))
