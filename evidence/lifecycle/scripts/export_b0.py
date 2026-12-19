import sys, json, hashlib
sys.path.insert(0, "/var/tmp/lc")
from api_common import req, read_secret, console_token
tok = console_token()["token"]
pw = read_secret("k0")
st, body, dt = req("POST", "/api/configbackup/export", {"passwordRequired": True, "password": pw}, token=tok)
print("export_status", st, "time_s", round(dt,3))
if st != 200:
    print("export_body", str(body)[:300]); sys.exit(1)
ref = body["configBackupReference"]["fileReference"]
print("warnings", body.get("warnings"), "passwordRequired_flag", body["configBackupReference"].get("passwordRequired"))
st2, hdrs, data, dt2 = req("GET", "/api/configbackup/download/" + ref, token=tok, raw=True,
                           headers={"configBackupFileReference": ref})
print("download_status", st2, "time_s", round(dt2,3), "size", len(data), "sha256", hashlib.sha256(data).hexdigest(),
      "content_type", hdrs.get("Content-Type"), "disposition", hdrs.get("Content-Disposition"))
if st2 == 200:
    open("/var/tmp/lc/b0.eblcfg", "wb").write(data)
