import sys, json, base64, subprocess, time, threading, hashlib, os
sys.path.insert(0, "/var/tmp/lc")
from api_common import req, read_secret

phase = sys.argv[1]
cur_name, next_name = sys.argv[2], sys.argv[3]
reps = int(sys.argv[4]) if len(sys.argv) > 4 else 2

def redis(cmd):
    return subprocess.check_output(["sudo", "-n", "redis-cli", "--raw"] + cmd, text=True).strip()
def jwt_claims(tok):
    p = tok.split(".")[1]; p += "=" * (-len(p) % 4)
    return json.loads(base64.urlsafe_b64decode(p))
def login(pw, xff="10.0.2.50"):
    st, body, dt = req("POST", "/api/adminconsole/authentication/login/ADMINCONSOLE",
                       {"currentPassword": pw}, headers={"appContext":"ADMINCONSOLE","X-Forwarded-For":xff}, timeout=300)
    return st, body, dt

cur_pw, next_pw = read_secret(cur_name), read_secret(next_name)
print("PHASE", phase, "current", cur_name, "next", next_name, "reps", reps)
print("cpu_count", os.cpu_count(), "epoch_start", redis(["get","token_revocation_epoch"]), "pw_exists", redis(["exists","consolePassword"]))

# direct PBKDF2 measurements (same params: PBKDF2-HMAC-SHA256, 600000 iterations, 16-byte salt for test vector, 32-byte key)
salt = bytes.fromhex("0123456789abcdef")
py_times = []
for _ in range(5):
    t = time.monotonic(); h = hashlib.pbkdf2_hmac("sha256", b"test-password", salt, 600000, 32); py_times.append(round((time.monotonic()-t)*1000, 2))
print("pbkdf2_python_ms", py_times)
os_times = []
for _ in range(5):
    t = time.monotonic()
    subprocess.check_output(["openssl","kdf","-keylen","32","-kdfopt","digest:SHA256","-kdfopt","pass:test-password",
                             "-kdfopt","salt:0123456789abcdef","-kdfopt","iter:600000","PBKDF2"])
    os_times.append(round((time.monotonic()-t)*1000, 2))
print("pbkdf2_openssl_ms", os_times, "(includes process start)")

# initial login and token
st, body, dt = login(cur_pw)
print("login_initial", st, "ms", round(dt*1000,2), "tv", jwt_claims(body["token"])["tv"] if st==200 else body)
if st != 200: raise SystemExit(1)
tok = body["token"]

# 3 more login timings with same password
for i in range(3):
    st, body, dt = login(cur_pw, xff=f"10.0.2.{60+i}")
    print("login", st, "ms", round(dt*1000,2), "tv", jwt_claims(body["token"])["tv"] if st==200 else body)
    if st == 200: tok = body["token"]

# wrong password timing (unique xff to avoid penalty affecting subsequent correct logins)
st, body, dt = login("definitely-wrong-password", xff="10.0.2.90")
print("login_wrong", st, "ms", round(dt*1000,2), "body", body)

# password changes + logins
a, b = cur_pw, next_pw
an, bn = cur_name, next_name
poll_lat = []
for i in range(reps):
    stop = threading.Event()
    lat = []
    def poller():
        while not stop.is_set():
            t0 = time.monotonic()
            try:
                pst, _, _ = req("GET", "/api/adminconsole/settings", timeout=60)
                lat.append((round((time.monotonic()-t0)*1000, 1), pst))
            except Exception as e:
                lat.append((round((time.monotonic()-t0)*1000, 1), "err"))
            time.sleep(0.05)
    th = threading.Thread(target=poller)
    th.start()
    time.sleep(0.15)
    st, body, dt = req("POST", "/api/adminconsole/authentication/enable", {"currentPassword": a, "newPassword": b},
                       token=tok, timeout=300)
    stop.set(); th.join()
    print("enable_change", an, "->", bn, "status", st, "ms", round(dt*1000,2), "body", body)
    if st != 200: raise SystemExit(1)
    print("poll_during_enable_count", len(lat), "max_ms", max([x[0] for x in lat]) if lat else None,
          "samples", lat[:20])
    # login new password
    st, body, dt = login(b)
    print("login_after_change", st, "ms", round(dt*1000,2), "tv", jwt_claims(body["token"])["tv"] if st==200 else body)
    if st != 200: raise SystemExit(1)
    tok = body["token"]
    a, b = b, a
    an, bn = bn, an
print("FINAL_PASSWORD", an, "epoch_end", redis(["get","token_revocation_epoch"]), "pw_exists", redis(["exists","consolePassword"]))
