#!/usr/bin/env python3
import base64
import hashlib
import io
import json
import secrets
import subprocess
import time
import urllib.error
import urllib.request
import zipfile

BASE = "http://127.0.0.1:3000"
XFF = "10.0.2.50"
DEVICE_ID = "device:a1b2c3d4e5f7"
PASSWORD = secrets.token_urlsafe(18)
TEST_PASSWORD = secrets.token_urlsafe(14)
checks = []


def check(name, condition, detail=""):
    checks.append({"name": name, "ok": bool(condition), "detail": detail})
    print(("PASS " if condition else "FAIL ") + name + ((" :: " + str(detail)) if detail else ""))
    if not condition:
        raise AssertionError(name + " :: " + str(detail))


def sh(command):
    p = subprocess.run(["sh", "-c", command], text=True, capture_output=True)
    return (p.stdout + p.stderr).strip()


def redis(*args):
    return sh("sudo -n redis-cli --raw " + " ".join(args)).strip()


def req(method, path, data=None, token=None, raw=False, xff=XFF, timeout=120):
    headers = {"X-Forwarded-For": xff}
    if token:
        headers["Authorization"] = "Bearer " + token
    body = None
    if data is not None:
        if isinstance(data, (bytes, bytearray)):
            body = bytes(data)
            headers.setdefault("Content-Type", "application/octet-stream")
        else:
            body = json.dumps(data).encode()
            headers.setdefault("Content-Type", "application/json")
    r = urllib.request.Request(BASE + path, data=body, headers=headers, method=method)
    start = time.monotonic()
    try:
        with urllib.request.urlopen(r, timeout=timeout) as resp:
            raw_body = resp.read()
            status = resp.status
            resp_headers = dict(resp.headers)
    except urllib.error.HTTPError as e:
        raw_body = e.read()
        status = e.code
        resp_headers = dict(e.headers)
    dt = time.monotonic() - start
    if raw:
        return status, raw_body, resp_headers, dt
    try:
        value = json.loads(raw_body.decode()) if raw_body else None
    except Exception:
        value = raw_body.decode(errors="replace")
    return status, value, dt


def token():
    status, body, _ = req("GET", "/api/adminconsole/authentication/token/ADMINCONSOLE")
    check("admin token endpoint", status == 200 and isinstance(body, dict) and body.get("token"), f"status={status}")
    return body["token"]


def api_status(path, token_value):
    status, body, _ = req("GET", path, token=token_value)
    return status, body


def device(token_value):
    status, body, _ = req("GET", "/api/adminconsole/devices/" + DEVICE_ID, token=token_value)
    check("get device", status == 200 and isinstance(body, dict), f"status={status}")
    return body


def set_device_name(token_value, name):
    dev = device(token_value)
    dev["name"] = name
    status, body, _ = req("PUT", "/api/adminconsole/devices/" + DEVICE_ID, dev, token=token_value)
    check("rename device to " + name, status == 200, f"status={status} body={str(body)[:200]}")


def upload(data, label, token_value=None):
    if token_value is None:
        token_value = token()
    status, body, _ = req("PUT", "/api/configbackup/upload", data, token=token_value)
    print(f"UPLOAD {label}: status={status} body={json.dumps(body, ensure_ascii=False) if isinstance(body, dict) else body}")
    return status, body


def verify_or_import(action, reference, password, include_keys=True, allow_unsigned=False, token_value=None):
    if token_value is None:
        token_value = token()
    payload = {"fileReference": reference, "includeKeys": include_keys, "allowUnsigned": allow_unsigned, "clientFileName": "live-test.eblcfg"}
    if password is not None:
        payload["password"] = password
    status, body, _ = req("POST", "/api/configbackup/" + action, payload, token=token_value)
    warning_ids = []
    if isinstance(body, dict) and isinstance(body.get("warnings"), list):
        warning_ids = [w.get("id") for w in body["warnings"] if isinstance(w, dict)]
    print(f"{action.upper()} {reference} includeKeys={include_keys} allowUnsigned={allow_unsigned} "
          f"password={'set' if password is not None else 'unset'}: status={status} warnings={warning_ids} "
          f"body={json.dumps(body, ensure_ascii=False)[:300] if status != 200 else ''}")
    return status, body, warning_ids


def parse_manifest(manifest_bytes):
    text = manifest_bytes.decode("utf-8", errors="replace")
    lines = text.replace("\r\n", "\n").split("\n")
    attrs = {}
    order = []
    current_key = None
    for line in lines:
        if line == "":
            continue
        if line.startswith(" ") and current_key is not None:
            attrs[current_key] += line[1:]
        elif ":" in line:
            key, value = line.split(":", 1)
            current_key = key
            order.append(key)
            attrs[key] = value.lstrip(" ")
    return attrs, order


def serialize_manifest(attrs, order):
    lines = ["Manifest-Version: 1.0"]
    seen = {"Manifest-Version"}
    for key in order:
        if key in seen or key not in attrs:
            continue
        seen.add(key)
        lines.append(f"{key}: {attrs[key]}")
    for key in attrs:
        if key not in seen:
            lines.append(f"{key}: {attrs[key]}")
    return ("\r\n".join(lines) + "\r\n\r\n").encode("utf-8")


def rebuild_zip(original, mutate_manifest=None, replace_entries=None):
    zin = zipfile.ZipFile(io.BytesIO(original))
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as zout:
        for info in zin.infolist():
            data = zin.read(info.filename)
            if info.filename == "META-INF/MANIFEST.MF" and mutate_manifest is not None:
                attrs, order = parse_manifest(data)
                mutate_manifest(attrs, order)
                data = serialize_manifest(attrs, order)
            if replace_entries and info.filename in replace_entries:
                data = replace_entries[info.filename]
            zout.writestr(info, data)
    return out.getvalue()


def sha(data):
    return hashlib.sha256(data).hexdigest()


def key_hashes():
    paths = ["/opt/eblocker-icap/keys/ssl/eblocker.cert",
             "/opt/eblocker-icap/keys/ssl/eblocker.key",
             "/opt/eblocker-icap/keys/ssl/eblocker.jks",
             "/opt/eblocker-icap/keys/ssl/icapserver.jks",
             "/opt/eblocker-icap/keys/ssl/parentControlRedirect.jks",
             "/opt/eblocker-icap/keys/ssl/registration-truststore.jks"]
    out = {}
    for path in paths:
        result = sh(f"sudo -n sha256sum {path}").split()
        out[path.rsplit("/", 1)[-1]] = result[0] if result else "missing"
    return out


def manifest_summary(attrs):
    salt = base64.b64decode(attrs.get("Backup-Auth-Salt", "")) if attrs.get("Backup-Auth-Salt") else b""
    mac = base64.b64decode(attrs.get("Backup-Auth-MAC", "")) if attrs.get("Backup-Auth-MAC") else b""
    return {
        "version": attrs.get("eBlocker-Backup-Version"),
        "schema": attrs.get("Schema-Version"),
        "passwordRequired": attrs.get("Password-Required"),
        "algorithm": attrs.get("Backup-Auth-Algorithm"),
        "kdf": attrs.get("Backup-Auth-KDF"),
        "iterations": attrs.get("Backup-Auth-Iterations"),
        "saltLen": len(salt),
        "macLen": len(mac),
        "keyCheckPresent": bool(attrs.get("Backup-Auth-Key-Check")),
        "authAttributeNames": sorted(k for k in attrs if k.startswith("Backup-Auth-")),
    }


print("timestamp", time.strftime("%Y-%m-%dT%H:%M:%S%z"))
print("clone boot_id", open("/proc/sys/kernel/random/boot_id").read().strip())
t = token()

# --- Export validation (F5) ---
for label, payload in [
    ("without password", {"passwordRequired": True}),
    ("empty password", {"passwordRequired": True, "password": ""}),
    ("blank password", {"passwordRequired": True, "password": "   "}),
    ("passwordRequired false", {"passwordRequired": False, "password": PASSWORD}),
]:
    status, body, _ = req("POST", "/api/configbackup/export", payload, token=t)
    print(f"EXPORT {label}: status={status} body={body}")
    check("export rejected: " + label, status == 400 and "password_required" in str(body), f"status={status} body={body}")

status, export_body, _ = req("POST", "/api/configbackup/export", {"passwordRequired": True, "password": PASSWORD}, token=t)
check("valid export 200", status == 200 and isinstance(export_body, dict), f"status={status} body={str(export_body)[:200]}")
ref = export_body["configBackupReference"]["fileReference"]
ref_meta = export_body["configBackupReference"]
print("EXPORT response reference:", json.dumps({k: ref_meta.get(k) for k in ["passwordRequired", "signed"]}, sort_keys=True),
      "warningCount=", len(export_body.get("warnings") or []))
check("export response passwordRequired/signed", ref_meta.get("passwordRequired") is True and ref_meta.get("signed") is True, json.dumps(ref_meta))
status, valid_backup, _, _ = req("GET", "/api/configbackup/download/" + ref, token=t, raw=True)
check("download valid v6 backup", status == 200 and len(valid_backup) > 1000, f"status={status} len={len(valid_backup)}")

with zipfile.ZipFile(io.BytesIO(valid_backup)) as zf:
    manifest_bytes = zf.read("META-INF/MANIFEST.MF")
    entry_names = zf.namelist()
attrs, order = parse_manifest(manifest_bytes)
summary = manifest_summary(attrs)
print("MANIFEST SUMMARY:", json.dumps(summary, sort_keys=True))
print("ARCHIVE ENTRIES:", json.dumps(entry_names))
check("v6 manifest fields", attrs.get("eBlocker-Backup-Version") == "6"
      and attrs.get("Password-Required") == "true"
      and attrs.get("Backup-Auth-Algorithm") == "HmacSHA256"
      and attrs.get("Backup-Auth-KDF") == "PBKDF2WithHmacSHA256"
      and int(attrs.get("Backup-Auth-Iterations", "0")) >= 120000
      and summary["saltLen"] >= 16 and summary["macLen"] == 32 and summary["keyCheckPresent"], json.dumps(summary))
check("no plaintext password in manifest/archive", PASSWORD not in manifest_bytes.decode("utf-8", errors="ignore")
      and PASSWORD.encode() not in valid_backup)
print("ARTIFACT sha256 valid-v6-backup:", sha(valid_backup), "bytes=", len(valid_backup))

# Valid upload response flags
status, up_meta = upload(valid_backup, "valid-v6", t)
check("valid upload response", status == 200 and isinstance(up_meta, dict) and up_meta.get("signed") is True
      and up_meta.get("passwordRequired") is True and up_meta.get("fileReference"), json.dumps(up_meta))
valid_ref = up_meta["fileReference"]

# --- F5 upload error handling ---
truncated = valid_backup[:len(valid_backup) // 2]
for label, data, expected in [
    ("garbage", b"this is not a jar file at all\n", "corrupted"),
    ("empty", b"", "corrupted"),
    ("truncated", truncated, "corrupted"),
]:
    status, body = upload(data, label, t)
    print(f"ARTIFACT sha256 upload-{label}:", sha(data), "bytes=", len(data))
    check("upload 400 not 500: " + label, status == 400 and expected in str(body), f"status={status} body={body}")

def make_unsupported_version(attrs_mut, order_mut):
    attrs_mut["eBlocker-Backup-Version"] = "99"
    order_mut[:] = [k for k in order_mut]

unsupported = rebuild_zip(valid_backup, make_unsupported_version)
status, body = upload(unsupported, "unsupported-version-99", t)
print("ARTIFACT sha256 unsupported-version:", sha(unsupported))
check("upload unsupported version 400", status == 400 and "unsupported_version" in str(body), f"status={status} body={body}")

# --- Legacy v5 build and upload ---
def downgrade_v5_remove_auth(attrs_mut, order_mut):
    attrs_mut["eBlocker-Backup-Version"] = "5"
    for key in list(attrs_mut):
        if key.startswith("Backup-Auth-"):
            del attrs_mut[key]

legacy = rebuild_zip(valid_backup, downgrade_v5_remove_auth)
print("ARTIFACT sha256 legacy-v5-unsigned:", sha(legacy), "bytes=", len(legacy))
status, legacy_meta = upload(legacy, "legacy-v5-unsigned", t)
check("legacy upload response signed=false", status == 200 and isinstance(legacy_meta, dict)
      and legacy_meta.get("signed") is False and legacy_meta.get("passwordRequired") is True, json.dumps(legacy_meta))
legacy_ref = legacy_meta["fileReference"]

status, body, _ = verify_or_import("verify", legacy_ref, PASSWORD, include_keys=True, allow_unsigned=False, token_value=t)
check("legacy verify rejected without allowUnsigned", status == 400 and "unsigned_backup" in str(body), f"status={status} body={body}")
status, body, _ = verify_or_import("import", legacy_ref, PASSWORD, include_keys=True, allow_unsigned=False, token_value=t)
check("legacy import rejected without allowUnsigned", status == 400 and "unsigned_backup" in str(body), f"status={status} body={body}")

# --- Downgrade tamper (v5 with auth retained) ---
def downgrade_v5_keep_auth(attrs_mut, order_mut):
    attrs_mut["eBlocker-Backup-Version"] = "5"

downgrade_auth = rebuild_zip(valid_backup, downgrade_v5_keep_auth)
print("ARTIFACT sha256 downgrade-v5-with-auth:", sha(downgrade_auth))
# upload downgrade-with-auth to get a reference (upload should not be 500; it may be 200 or 400)
status_up, up_down = upload(downgrade_auth, "downgrade-v5-with-auth", t)
if status_up == 200 and isinstance(up_down, dict):
    for action in ["verify", "import"]:
        st, bd, _ = verify_or_import(action, up_down["fileReference"], PASSWORD, include_keys=True, allow_unsigned=True, token_value=t)
        check("v5 with auth metrics -> integrity_failed (" + action + ")", st == 400 and "integrity_failed" in str(bd), f"status={st} body={bd}")
else:
    check("v5 with auth upload rejected client error", status_up == 400 and "integrity_failed" in str(up_down), f"status={status_up} body={up_down}")

# --- Manifest downgrade (v5 auth removed) verify/import -> unsigned_backup ---
status, mp = upload(legacy, "legacy-v5-for-downgrade-check", t)
check("legacy second upload", status == 200 and mp.get("signed") is False)
legacy_ref2 = mp["fileReference"]
status, body, _ = verify_or_import("verify", legacy_ref2, PASSWORD, include_keys=True, allow_unsigned=False, token_value=t)
check("v5 auth removed verify -> unsigned_backup", status == 400 and "unsigned_backup" in str(body), f"status={status} body={body}")

# --- Tamper plaintext entry -> integrity_failed before provider/state ---
users_original = zipfile.ZipFile(io.BytesIO(valid_backup)).read("eblocker-config/users.json")
if b"VM Test Device" in users_original:
    users_tampered = users_original.replace(b"VM Test Device", b"Tampered Marker Device")
else:
    users_tampered = users_original + b" "
tampered_entry = rebuild_zip(valid_backup, replace_entries={"eblocker-config/users.json": users_tampered})
print("ARTIFACT sha256 tampered-entry-v6:", sha(tampered_entry))
status, up_tamper = upload(tampered_entry, "tampered-entry-v6", t)
check("tampered entry upload accepted (needs password to verify MAC)", status == 200 and isinstance(up_tamper, dict), f"status={status} body={up_tamper}")
tamper_ref = up_tamper["fileReference"]
before_name = device(t)["name"]
for action in ["verify", "import"]:
    status, body, _ = verify_or_import(action, tamper_ref, PASSWORD, include_keys=True, allow_unsigned=False, token_value=t)
    check("tampered entry " + action + " -> integrity_failed", status == 400 and "integrity_failed" in str(body), f"status={status} body={body}")
check("tampered import did not change device", device(t)["name"] == before_name, f"name={device(t)['name']}")

# --- Manifest schema tamper -> integrity_failed ---
def tamper_schema(attrs_mut, order_mut):
    attrs_mut["Schema-Version"] = str(int(attrs_mut.get("Schema-Version", "0")) + 1)

tampered_schema = rebuild_zip(valid_backup, tamper_schema)
print("ARTIFACT sha256 tampered-manifest-schema:", sha(tampered_schema))
status, up_schema = upload(tampered_schema, "tampered-schema", t)
check("tampered schema upload accepted", status == 200, f"status={status} body={up_schema}")
for action in ["verify", "import"]:
    status, body, _ = verify_or_import(action, up_schema["fileReference"], PASSWORD, include_keys=True, allow_unsigned=False, token_value=t)
    check("tampered schema " + action + " -> integrity_failed", status == 400 and "integrity_failed" in str(body), f"status={status} body={body}")

# --- Wrong/missing password on v6 ---
for action in ["verify", "import"]:
    status, body, _ = verify_or_import(action, valid_ref, "definitely-wrong-password", include_keys=True, allow_unsigned=False, token_value=t)
    check("wrong password " + action + " -> 400 invalid_password", status == 400 and "invalid_password" in str(body), f"status={status} body={body}")
    status, body, _ = verify_or_import(action, valid_ref, None, include_keys=True, allow_unsigned=False, token_value=t)
    check("missing password " + action + " -> 400 password_required", status == 400 and "password_required" in str(body), f"status={status} body={body}")
    status, body, _ = verify_or_import(action, valid_ref, "", include_keys=True, allow_unsigned=False, token_value=t)
    check("empty password " + action + " -> 400 password_required", status == 400 and "password_required" in str(body), f"status={status} body={body}")

# --- includeKeys=false: verify 200, MAC still checked; import doesn't touch keys ---
status, body, warn_ids = verify_or_import("verify", valid_ref, PASSWORD, include_keys=False, allow_unsigned=False, token_value=t)
check("v6 verify includeKeys=false 200 with key-skip warnings", status == 200 and any("NO_PASSWORD" in str(w).upper() for w in warn_ids), f"status={status} warnings={warn_ids}")
hashes_before = key_hashes()
print("KEY HASHES before includeKeys=false import:", json.dumps(hashes_before, sort_keys=True))
set_device_name(t, "Restore Marker NoKeys")
status, body, warn_ids = verify_or_import("import", valid_ref, PASSWORD, include_keys=False, allow_unsigned=False, token_value=t)
check("v6 import includeKeys=false 200", status == 200, f"status={status} body={body}")
check("includeKeys=false restored device marker", device(t)["name"] == "VM Test Device", f"name={device(t)['name']}")
hashes_after = key_hashes()
check("includeKeys=false left CA/JKS unchanged", hashes_after == hashes_before,
      f"before={hashes_before} after={hashes_after}")

# --- Valid v6 import with keys/restore effect ---
t = token()
set_device_name(t, "Restore Marker Keys")
status, body, warn_ids = verify_or_import("verify", valid_ref, PASSWORD, include_keys=True, allow_unsigned=False, token_value=t)
check("v6 verify includeKeys=true 200", status == 200, f"status={status} body={body}")
status, body, warn_ids = verify_or_import("import", valid_ref, PASSWORD, include_keys=True, allow_unsigned=False, token_value=t)
check("v6 import includeKeys=true 200", status == 200, f"status={status} body={body}")
t = token()
dev_after = device(t)
check("valid v6 import restored device marker", dev_after.get("name") == "VM Test Device", f"name={dev_after.get('name')}")
print("DEVICE AFTER RESTORE:", json.dumps({"name": dev_after.get("name"), "ipAddresses": dev_after.get("ipAddresses"),
                                            "sslEnabled": dev_after.get("sslEnabled")}, sort_keys=True))
print("KEY HASHES after includeKeys=true import:", json.dumps(key_hashes(), sort_keys=True))

# --- Legacy unsigned verify/import with allowUnsigned=true + password ---
status, body, warn_ids = verify_or_import("verify", legacy_ref, PASSWORD, include_keys=True, allow_unsigned=True, token_value=t)
check("legacy verify allowUnsigned=true 200", status == 200, f"status={status} body={body}")
status, body, warn_ids = verify_or_import("import", legacy_ref, PASSWORD, include_keys=True, allow_unsigned=True, token_value=t)
check("legacy import allowUnsigned=true 200", status == 200, f"status={status} body={body}")
t = token()

# --- F6 after restore: device IPs cleared, executeReset with unknown IP -> no 500 ---
status, dev_after_restore, _ = req("GET", "/api/adminconsole/devices/" + DEVICE_ID, token=t)
print("DEVICE AFTER RESTORE (F6):", json.dumps({"name": dev_after_restore.get("name"),
                                                 "ipAddresses": dev_after_restore.get("ipAddresses")}, sort_keys=True))
check("restore cleared device IPs", isinstance(dev_after_restore, dict) and not dev_after_restore.get("ipAddresses"),
      f"ips={dev_after_restore.get('ipAddresses') if isinstance(dev_after_restore, dict) else dev_after_restore}")
status, init_body, _ = req("POST", "/api/adminconsole/authentication/initiateReset", {}, token=t)
check("initiate reset", status == 200 and isinstance(init_body, dict) and init_body.get("resetToken"), f"status={status} body={str(init_body)[:200]}")
reset_token = init_body["resetToken"]
status, body, _ = req("POST", "/api/adminconsole/authentication/executeReset", {"resetToken": reset_token},
                      token=t, xff="10.0.2.50")
print("F6 executeReset unknown IP 10.0.2.50:", status, body)
check("F6 executeReset unknown IP no 500", status != 500 and status in (200, 401), f"status={status} body={body}")
if status == 401:
    check("F6 executeReset returns reboot-required or auth error", "error.password.reset.reboot.required" in str(body)
          or "token" in str(body).lower(), f"body={body}")
req("POST", "/api/adminconsole/authentication/cancelReset", {"resetToken": reset_token}, token=t, xff="10.0.2.50")

# --- F6 enable/disable with unknown IP -> no 500 ---
status, enable_body, _ = req("POST", "/api/adminconsole/authentication/enable",
                             {"currentPassword": "", "newPassword": TEST_PASSWORD}, token=t, xff="10.0.2.99")
print("F6 enable unknown IP 10.0.2.99:", status, str(enable_body)[:200])
check("F6 enable unknown IP no 500", status == 200, f"status={status} body={enable_body}")
# login requires appContext header; use explicit request below
r = urllib.request.Request(BASE + "/api/adminconsole/authentication/login/ADMINCONSOLE",
                           data=json.dumps({"currentPassword": TEST_PASSWORD}).encode(),
                           headers={"Content-Type": "application/json", "X-Forwarded-For": "10.0.2.99",
                                    "appContext": "ADMINCONSOLE"}, method="POST")
try:
    with urllib.request.urlopen(r, timeout=30) as resp:
        status = resp.status
        login_body = json.loads(resp.read().decode())
except urllib.error.HTTPError as e:
    status = e.code
    login_body = e.read().decode(errors="replace")
print("F6 login after enable unknown IP:", status)
check("F6 login after enable", status == 200 and isinstance(login_body, dict) and login_body.get("token"), f"status={status}")
new_t = login_body["token"]
status, disable_body, _ = req("POST", "/api/adminconsole/authentication/disable",
                              {"currentPassword": TEST_PASSWORD}, token=new_t, xff="10.0.2.99")
print("F6 disable unknown IP 10.0.2.99:", status, str(disable_body)[:200])
check("F6 disable unknown IP no 500", status == 200, f"status={status} body={disable_body}")
status, tok_after, _ = req("GET", "/api/adminconsole/authentication/token/ADMINCONSOLE")
print("POST-F6 token passwordRequired:", tok_after.get("passwordRequired") if isinstance(tok_after, dict) else tok_after)
check("password disabled restored", status == 200 and isinstance(tok_after, dict) and tok_after.get("passwordRequired") is False)

print("FINAL redis epoch/pw:", redis("get", "token_revocation_epoch"), redis("exists", "consolePassword"))
print("SUMMARY:", json.dumps({"checks": len(checks), "failed": sum(1 for c in checks if not c["ok"]),
                              "artifacts": {
                                  "valid-v6": sha(valid_backup),
                                  "legacy-v5": sha(legacy),
                                  "downgrade-v5-with-auth": sha(downgrade_auth),
                                  "tampered-entry-v6": sha(tampered_entry),
                                  "tampered-schema": sha(tampered_schema),
                                  "unsupported-version": sha(unsupported),
                              }}, sort_keys=True))
