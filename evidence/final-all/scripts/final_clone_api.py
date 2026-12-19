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
    return sh("redis-cli --raw " + " ".join(args)).strip()


def req(method, path, data=None, token=None, raw=False, xff=XFF, timeout=120, extra_headers=None):
    headers = {"X-Forwarded-For": xff}
    if token:
        headers["Authorization"] = "Bearer " + token
    if extra_headers:
        headers.update(extra_headers)
    body = None
    if data is not None:
        if isinstance(data, (bytes, bytearray)):
            body = bytes(data)
            headers.setdefault("Content-Type", "application/octet-stream")
        else:
            body = json.dumps(data).encode()
            headers.setdefault("Content-Type", "application/json")
    r = urllib.request.Request(BASE + path, data=body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(r, timeout=timeout) as resp:
            raw_body = resp.read()
            status = resp.status
    except urllib.error.HTTPError as e:
        raw_body = e.read()
        status = e.code
    if raw:
        return status, raw_body
    try:
        value = json.loads(raw_body.decode()) if raw_body else None
    except Exception:
        value = raw_body.decode(errors="replace")
    return status, value


def token():
    status, body = req("GET", "/api/adminconsole/authentication/token/ADMINCONSOLE")
    check("admin token endpoint", status == 200 and isinstance(body, dict) and body.get("token"), f"status={status}")
    return body["token"]


def claims(tok):
    payload = tok.split(".")[1]
    payload += "=" * (-len(payload) % 4)
    return json.loads(base64.urlsafe_b64decode(payload))


def device(token_value):
    status, body = req("GET", "/api/adminconsole/devices/" + DEVICE_ID, token=token_value)
    check("get device", status == 200 and isinstance(body, dict), f"status={status}")
    return body


def set_device_name(token_value, name):
    dev = device(token_value)
    dev["name"] = name
    status, body = req("PUT", "/api/adminconsole/devices/" + DEVICE_ID, dev, token=token_value)
    check("rename device to " + name, status == 200, f"status={status} body={str(body)[:200]}")


def upload(data, label, token_value=None):
    if token_value is None:
        token_value = token()
    status, body = req("PUT", "/api/configbackup/upload", data, token=token_value)
    print(f"UPLOAD {label}: status={status} body={json.dumps(body, ensure_ascii=False)[:300] if isinstance(body, dict) else str(body)[:200]}")
    return status, body


def verify_or_import(action, reference, password, include_keys=True, allow_unsigned=False, token_value=None):
    if token_value is None:
        token_value = token()
    payload = {"fileReference": reference, "includeKeys": include_keys, "allowUnsigned": allow_unsigned, "clientFileName": "live-v7-test.eblcfg"}
    if password is not None:
        payload["password"] = password
    status, body = req("POST", "/api/configbackup/" + action, payload, token=token_value)
    warning_ids = []
    if isinstance(body, dict) and isinstance(body.get("warnings"), list):
        warning_ids = [w.get("id") for w in body["warnings"] if isinstance(w, dict)]
    print(f"{action.upper()} includeKeys={include_keys} password={'set' if password is not None else 'unset'}: "
          f"status={status} warnings={warning_ids} body={json.dumps(body, ensure_ascii=False)[:240] if status != 200 else ''}")
    return status, body, warning_ids


def parse_manifest(manifest_bytes):
    text = manifest_bytes.decode("utf-8", errors="replace")
    lines = text.replace("\r\n", "\n").split("\n")
    attrs, order, current_key = {}, [], None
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
    paths = [
        "/opt/eblocker-icap/keys/ssl/eblocker.cert",
        "/opt/eblocker-icap/keys/ssl/eblocker.key",
        "/opt/eblocker-icap/keys/ssl/eblocker.jks",
        "/opt/eblocker-icap/keys/ssl/icapserver.jks",
        "/opt/eblocker-icap/keys/ssl/parentControlRedirect.jks",
        "/opt/eblocker-icap/keys/ssl/registration-truststore.jks",
    ]
    out = {}
    for path in paths:
        try:
            out[path.rsplit("/", 1)[-1]] = hashlib.sha256(open(path, "rb").read()).hexdigest()
        except Exception as e:
            out[path.rsplit("/", 1)[-1]] = "missing:" + type(e).__name__
    return out


def manifest_summary(attrs):
    def b64len(name):
        value = attrs.get(name)
        if not value:
            return 0
        try:
            return len(base64.b64decode(value))
        except Exception:
            return -1
    auth_salt = attrs.get("Backup-Auth-Salt", "")
    enc_salt = attrs.get("Backup-Encryption-Salt", "")
    return {
        "version": attrs.get("eBlocker-Backup-Version"),
        "schema": attrs.get("Schema-Version"),
        "passwordRequired": attrs.get("Password-Required"),
        "algorithm": attrs.get("Backup-Auth-Algorithm"),
        "kdf": attrs.get("Backup-Auth-KDF"),
        "iterations": attrs.get("Backup-Auth-Iterations"),
        "saltLen": b64len("Backup-Auth-Salt"),
        "macLen": b64len("Backup-Auth-MAC"),
        "keyCheckPresent": bool(attrs.get("Backup-Auth-Key-Check")),
        "authAttributeNames": sorted(k for k in attrs if k.startswith("Backup-Auth-")),
        "encryptionAlgorithm": attrs.get("Backup-Encryption-Algorithm"),
        "encryptionKdf": attrs.get("Backup-Encryption-KDF"),
        "encryptionIterations": attrs.get("Backup-Encryption-Iterations"),
        "encryptionSaltLen": b64len("Backup-Encryption-Salt"),
        "encryptionSaltMatchesAuthSalt": bool(auth_salt and enc_salt and auth_salt == enc_salt),
        "encryptionAttributeNames": sorted(k for k in attrs if k.startswith("Backup-Encryption-")),
    }


print("timestamp", time.strftime("%Y-%m-%dT%H:%M:%S%z"))
print("clone boot_id", open("/proc/sys/kernel/random/boot_id").read().strip())
t = token()

# Verify local-license provisioning before backup tests
status, setup_info = req("GET", "/api/adminconsole/setup/info", token=t)
check("local mode setupInfo", status == 200 and setup_info.get("localMode") is True and setup_info.get("setupRequired") is False,
      json.dumps(setup_info))
status, reg = req("GET", "/api/adminconsole/registration", token=t)
check("local license registration", status == 200 and reg.get("localMode") is True
      and reg.get("registrationState") == "OK_UNREGISTERED"
      and (reg.get("productInfo") or {}).get("productId") == "FAMLFT"
      and (reg.get("productInfo") or {}).get("productFeatures") == ["WOL", "BAS", "PRO", "FAM"], json.dumps(reg))

# --- Export v7 ---
status, export_body = req("POST", "/api/configbackup/export", {"passwordRequired": True, "password": PASSWORD}, token=t)
check("valid v7 export 200", status == 200 and isinstance(export_body, dict), f"status={status} body={str(export_body)[:200]}")
ref_meta = export_body["configBackupReference"]
ref = ref_meta["fileReference"]
print("EXPORT response reference:", json.dumps({k: ref_meta.get(k) for k in ["passwordRequired", "signed"]}, sort_keys=True))
check("export response passwordRequired/signed", ref_meta.get("passwordRequired") is True and ref_meta.get("signed") is True,
      json.dumps(ref_meta))
status, valid_backup = req("GET", "/api/configbackup/download/" + ref, token=t, raw=True)
check("download valid v7 backup", status == 200 and len(valid_backup) > 1000, f"status={status} len={len(valid_backup)}")

with zipfile.ZipFile(io.BytesIO(valid_backup)) as zf:
    manifest_bytes = zf.read("META-INF/MANIFEST.MF")
    entry_names = zf.namelist()
attrs, order = parse_manifest(manifest_bytes)
summary = manifest_summary(attrs)
print("MANIFEST SUMMARY:", json.dumps(summary, sort_keys=True))
print("ARCHIVE ENTRIES:", json.dumps(entry_names))
check("v7 manifest/auth/encryption fields",
      summary["version"] == "7" and summary["passwordRequired"] == "true"
      and summary["algorithm"] == "HmacSHA256" and summary["kdf"] == "PBKDF2WithHmacSHA256"
      and int(summary["iterations"] or "0") >= 120000
      and summary["saltLen"] >= 16 and summary["macLen"] == 32 and summary["keyCheckPresent"]
      and summary["encryptionAlgorithm"] == "AES-256-GCM"
      and summary["encryptionKdf"] == "PBKDF2WithHmacSHA256"
      and summary["encryptionIterations"] == summary["iterations"]
      and summary["encryptionSaltLen"] >= 16 and summary["encryptionSaltMatchesAuthSalt"]
      and summary["authAttributeNames"] == sorted([
          "Backup-Auth-Algorithm", "Backup-Auth-KDF", "Backup-Auth-Iterations",
          "Backup-Auth-Salt", "Backup-Auth-MAC", "Backup-Auth-Key-Check"])
      and summary["encryptionAttributeNames"] == sorted([
          "Backup-Encryption-Algorithm", "Backup-Encryption-KDF",
          "Backup-Encryption-Iterations", "Backup-Encryption-Salt"]),
      json.dumps(summary))
check("v7 no plaintext backup password in manifest/archive",
      PASSWORD not in manifest_bytes.decode("utf-8", errors="ignore") and PASSWORD.encode() not in valid_backup)
print("ARTIFACT sha256 valid-v7-backup:", sha(valid_backup), "bytes=", len(valid_backup))

status, up_meta = upload(valid_backup, "valid-v7", t)
check("valid v7 upload response", status == 200 and isinstance(up_meta, dict) and up_meta.get("signed") is True
      and up_meta.get("passwordRequired") is True and up_meta.get("fileReference"), json.dumps(up_meta))
valid_ref = up_meta["fileReference"]

# --- Wrong/missing/empty password on v7 ---
for action in ["verify", "import"]:
    status, body, _ = verify_or_import(action, valid_ref, "definitely-wrong-password", include_keys=True, token_value=t)
    check("v7 wrong password " + action + " -> 400 invalid_password", status == 400 and "invalid_password" in str(body),
          f"status={status} body={body}")
    status, body, _ = verify_or_import(action, valid_ref, None, include_keys=True, token_value=t)
    check("v7 missing password " + action + " -> 400 password_required", status == 400 and "password_required" in str(body),
          f"status={status} body={body}")
    status, body, _ = verify_or_import(action, valid_ref, "", include_keys=True, token_value=t)
    check("v7 empty password " + action + " -> 400 password_required", status == 400 and "password_required" in str(body),
          f"status={status} body={body}")

# --- Tampered entry / manifest -> integrity_failed and no state change ---
users_original = zipfile.ZipFile(io.BytesIO(valid_backup)).read("eblocker-config/users.json")
if b"VM Test Device" in users_original:
    users_tampered = users_original.replace(b"VM Test Device", b"Tampered Marker Device")
else:
    users_tampered = users_original + b" "
tampered_entry = rebuild_zip(valid_backup, replace_entries={"eblocker-config/users.json": users_tampered})
print("ARTIFACT sha256 tampered-entry-v7:", sha(tampered_entry))
status, up_tamper = upload(tampered_entry, "tampered-entry-v7", t)
check("tampered v7 upload accepted", status == 200 and isinstance(up_tamper, dict) and up_tamper.get("fileReference"),
      f"status={status} body={up_tamper}")
tamper_ref = up_tamper["fileReference"]
before_name = device(t)["name"]
for action in ["verify", "import"]:
    status, body, _ = verify_or_import(action, tamper_ref, PASSWORD, include_keys=True, token_value=t)
    check("tampered v7 entry " + action + " -> 400 integrity_failed", status == 400 and "integrity_failed" in str(body),
          f"status={status} body={body}")
check("tampered v7 import did not change device", device(t)["name"] == before_name, f"name={device(t)['name']}")

def tamper_schema(attrs_mut, order_mut):
    attrs_mut["Schema-Version"] = str(int(attrs_mut.get("Schema-Version", "0")) + 1)

tampered_schema = rebuild_zip(valid_backup, tamper_schema)
print("ARTIFACT sha256 tampered-manifest-schema-v7:", sha(tampered_schema))
status, up_schema = upload(tampered_schema, "tampered-schema-v7", t)
check("tampered v7 schema upload accepted", status == 200 and isinstance(up_schema, dict), f"status={status} body={up_schema}")
status, body, _ = verify_or_import("verify", up_schema["fileReference"], PASSWORD, include_keys=True, token_value=t)
check("tampered v7 schema verify -> 400 integrity_failed", status == 400 and "integrity_failed" in str(body),
      f"status={status} body={body}")

# --- includeKeys=false verify/import: keys unchanged ---
status, body, warn_ids = verify_or_import("verify", valid_ref, PASSWORD, include_keys=False, token_value=t)
check("v7 verify includeKeys=false 200 with key-skip warnings",
      status == 200 and any("NO_PASSWORD" in str(w).upper() for w in warn_ids), f"status={status} warnings={warn_ids}")
hashes_before = key_hashes()
print("KEY HASHES before includeKeys=false import:", json.dumps(hashes_before, sort_keys=True))
set_device_name(t, "v7 NoKeys Marker")
status, body, warn_ids = verify_or_import("import", valid_ref, PASSWORD, include_keys=False, token_value=t)
check("v7 import includeKeys=false 200", status == 200, f"status={status} body={body}")
t = token()
check("v7 includeKeys=false restored device marker", device(t)["name"] == "VM Test Device", f"name={device(t)['name']}")
hashes_after = key_hashes()
check("v7 includeKeys=false left CA/JKS unchanged", hashes_after == hashes_before,
      f"before={hashes_before} after={hashes_after}")

# --- valid v7 verify/import with keys ---
set_device_name(t, "v7 Keys Marker")
status, body, warn_ids = verify_or_import("verify", valid_ref, PASSWORD, include_keys=True, token_value=t)
check("v7 verify includeKeys=true 200", status == 200, f"status={status} body={body}")
status, body, warn_ids = verify_or_import("import", valid_ref, PASSWORD, include_keys=True, token_value=t)
check("v7 import includeKeys=true 200", status == 200, f"status={status} body={body}")
t = token()
dev_after = device(t)
check("valid v7 import restored device marker", dev_after.get("name") == "VM Test Device", f"name={dev_after.get('name')}")
print("DEVICE AFTER V7 RESTORE:", json.dumps({"name": dev_after.get("name"),
                                               "ipAddresses": dev_after.get("ipAddresses"),
                                               "sslEnabled": dev_after.get("sslEnabled")}, sort_keys=True))

# --- F4 / SEC-24: restore backup exported without console password clears password, revokes tokens ---
status, tok_before = req("GET", "/api/adminconsole/authentication/token/ADMINCONSOLE")
check("F4 precondition password disabled", status == 200 and tok_before.get("passwordRequired") is False,
      f"status={status} passwordRequired={tok_before.get('passwordRequired') if isinstance(tok_before, dict) else tok_before}")
t = tok_before["token"]
epoch_before = int(redis("get", "token_revocation_epoch"))
print("F4 epoch before export/enable:", epoch_before)
status, f4_export = req("POST", "/api/configbackup/export", {"passwordRequired": True, "password": PASSWORD}, token=t)
check("F4 export without console password 200", status == 200 and isinstance(f4_export, dict), f"status={status} body={str(f4_export)[:200]}")
f4_ref = f4_export["configBackupReference"]["fileReference"]
status, f4_backup = req("GET", "/api/configbackup/download/" + f4_ref, token=t, raw=True)
check("F4 download backup", status == 200 and len(f4_backup) > 1000, f"status={status} len={len(f4_backup)}")
print("ARTIFACT sha256 f4-no-password-backup:", sha(f4_backup), "bytes=", len(f4_backup))
check("F4 no console password in Redis before enable", redis("exists", "consolePassword") == "0",
      f"exists={redis('exists', 'consolePassword')}")

# Mutate data after export so the restore effect is observable
set_device_name(t, "F4 Restore Marker")
# Enable admin password
status, enable_body = req("POST", "/api/adminconsole/authentication/enable",
                          {"currentPassword": "", "newPassword": TEST_PASSWORD}, token=t, xff="10.0.2.50")
check("F4 enable admin password 200", status == 200, f"status={status} body={str(enable_body)[:200]}")
epoch_after_enable = int(redis("get", "token_revocation_epoch"))
print("F4 epoch after password enable:", epoch_after_enable)
check("F4 password enable advanced epoch", epoch_after_enable > epoch_before, f"{epoch_before}->{epoch_after_enable}")
status, body = req("GET", "/api/adminconsole/setup/info", token=t)
check("F4 old pre-enable token rejected", status == 401, f"status={status} body={body}")

# Login with enabled password
status, login_body = req("POST", "/api/adminconsole/authentication/login/ADMINCONSOLE",
                         {"currentPassword": TEST_PASSWORD},
                         extra_headers={"appContext": "ADMINCONSOLE"}, xff="10.0.2.50")
check("F4 login with enabled password 200", status == 200 and isinstance(login_body, dict) and login_body.get("token"),
      f"status={status}")
admin_t = login_body["token"]
print("F4 admin token claims:", json.dumps({k: claims(admin_t).get(k) for k in ["tv", "acx", "aut"]}, sort_keys=True))
check("F4 login token carries current epoch", claims(admin_t).get("tv") == epoch_after_enable,
      f"tv={claims(admin_t).get('tv')} epoch={epoch_after_enable}")
status, proginfo = req("GET", "/api/adminconsole/setup/info", token=admin_t)
check("F4 admin token works", status == 200, f"status={status}")

# Upload and import the backup exported without console password
status, up_f4 = upload(f4_backup, "f4-no-console-password", admin_t)
check("F4 upload backup 200", status == 200 and isinstance(up_f4, dict) and up_f4.get("fileReference"), f"status={status} body={up_f4}")
f4_upload_ref = up_f4["fileReference"]
status, body, _ = verify_or_import("verify", f4_upload_ref, PASSWORD, include_keys=True, token_value=admin_t)
check("F4 verify backup 200", status == 200, f"status={status} body={body}")
status, body, _ = verify_or_import("import", f4_upload_ref, PASSWORD, include_keys=True, token_value=admin_t)
check("F4 import backup 200", status == 200, f"status={status} body={body}")

epoch_after_import = int(redis("get", "token_revocation_epoch"))
print("F4 epoch after import:", epoch_after_import)
check("F4 import advanced token epoch", epoch_after_import > epoch_after_enable, f"{epoch_after_enable}->{epoch_after_import}")
check("F4 console password removed from Redis", redis("exists", "consolePassword") == "0",
      f"exists={redis('exists', 'consolePassword')}")
status, body = req("GET", "/api/adminconsole/setup/info", token=admin_t)
check("F4 pre-import admin token invalidated", status == 401, f"status={status} body={body}")

# Token endpoint must report passwordRequired=false again; fresh token works and reflects restored data
status, tok_after = req("GET", "/api/adminconsole/authentication/token/ADMINCONSOLE")
check("F4 token endpoint after restore passwordRequired=false",
      status == 200 and isinstance(tok_after, dict) and tok_after.get("passwordRequired") is False and tok_after.get("token"),
      f"status={status} passwordRequired={tok_after.get('passwordRequired') if isinstance(tok_after, dict) else tok_after}")
fresh_t = tok_after["token"]
print("F4 fresh token claims:", json.dumps({k: claims(fresh_t).get(k) for k in ["tv", "acx", "aut"]}, sort_keys=True))
check("F4 fresh token carries new epoch", claims(fresh_t).get("tv") == epoch_after_import,
      f"tv={claims(fresh_t).get('tv')} epoch={epoch_after_import}")
dev_after_f4 = device(fresh_t)
check("F4 restored data marker", dev_after_f4.get("name") == "VM Test Device", f"name={dev_after_f4.get('name')}")
status, reg_after = req("GET", "/api/adminconsole/registration", token=fresh_t)
check("F4 local license remains active after restore", status == 200 and reg_after.get("localMode") is True
      and reg_after.get("registrationState") == "OK_UNREGISTERED", json.dumps(reg_after)[:300])

print("FINAL redis epoch/pw:", redis("get", "token_revocation_epoch"), redis("exists", "consolePassword"))
print("SUMMARY:", json.dumps({
    "checks": len(checks),
    "failed": sum(1 for c in checks if not c["ok"]),
    "artifacts": {
        "valid-v7": sha(valid_backup),
        "tampered-entry-v7": sha(tampered_entry),
        "tampered-schema-v7": sha(tampered_schema),
        "f4-no-password-backup": sha(f4_backup),
    },
    "epochs": {
        "before": epoch_before,
        "afterEnable": epoch_after_enable,
        "afterImport": epoch_after_import,
    }
}, sort_keys=True))
