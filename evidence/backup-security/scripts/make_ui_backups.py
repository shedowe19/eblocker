#!/usr/bin/env python3
import base64
import hashlib
import io
import json
import os
import sys
import urllib.error
import urllib.request
import zipfile
from pathlib import Path

BASE = "http://127.0.0.1:33100"
XFF = "10.0.2.50"
PASSWORD = os.environ["UI_BACKUP_PASSWORD"]
OUT = Path("/tmp/opencode/open-work/ui-backups")
OUT.mkdir(parents=True, exist_ok=True)


def req(method, path, data=None, token=None, raw=False):
    headers = {"X-Forwarded-For": XFF}
    if token:
        headers["Authorization"] = "Bearer " + token
    body = None
    if data is not None:
        if isinstance(data, (bytes, bytearray)):
            body = bytes(data)
            headers["Content-Type"] = "application/octet-stream"
        else:
            body = json.dumps(data).encode()
            headers["Content-Type"] = "application/json"
    r = urllib.request.Request(BASE + path, data=body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(r, timeout=120) as resp:
            raw_body = resp.read()
            status = resp.status
    except urllib.error.HTTPError as e:
        raw_body = e.read()
        status = e.code
    if raw:
        return status, raw_body
    try:
        val = json.loads(raw_body.decode()) if raw_body else None
    except Exception:
        val = raw_body.decode(errors="replace")
    return status, val


def parse_manifest(manifest_bytes):
    text = manifest_bytes.decode("utf-8", errors="replace")
    lines = text.replace("\r\n", "\n").split("\n")
    attrs, order, current = {}, [], None
    for line in lines:
        if line == "":
            continue
        if line.startswith(" ") and current is not None:
            attrs[current] += line[1:]
        elif ":" in line:
            key, value = line.split(":", 1)
            current = key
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


status, tokresp = req("GET", "/api/adminconsole/authentication/token/ADMINCONSOLE")
assert status == 200 and tokresp.get("token"), (status, tokresp)
token = tokresp["token"]
status, export_body = req("POST", "/api/configbackup/export", {"passwordRequired": True, "password": PASSWORD}, token=token)
assert status == 200, (status, export_body)
ref = export_body["configBackupReference"]["fileReference"]
status, valid = req("GET", "/api/configbackup/download/" + ref, token=token, raw=True)
assert status == 200 and len(valid) > 1000, (status, len(valid))

(OUT / "valid-v6.eblcfg").write_bytes(valid)


def downgrade(attrs, order):
    attrs["eBlocker-Backup-Version"] = "5"
    for key in list(attrs):
        if key.startswith("Backup-Auth-"):
            del attrs[key]


legacy = rebuild_zip(valid, downgrade)
(OUT / "legacy-v5.eblcfg").write_bytes(legacy)

with zipfile.ZipFile(io.BytesIO(valid)) as zf:
    users = zf.read("eblocker-config/users.json")
tampered_users = users.replace(b"VM Test Device", b"Tampered Marker Device") if b"VM Test Device" in users else users + b" "
tampered = rebuild_zip(valid, replace_entries={"eblocker-config/users.json": tampered_users})
(OUT / "tampered-v6.eblcfg").write_bytes(tampered)

with zipfile.ZipFile(io.BytesIO(valid)) as zf:
    manifest = zf.read("META-INF/MANIFEST.MF")
attrs, _ = parse_manifest(manifest)
summary = {
    "version": attrs.get("eBlocker-Backup-Version"),
    "schema": attrs.get("Schema-Version"),
    "passwordRequired": attrs.get("Password-Required"),
    "algorithm": attrs.get("Backup-Auth-Algorithm"),
    "kdf": attrs.get("Backup-Auth-KDF"),
    "iterations": attrs.get("Backup-Auth-Iterations"),
    "saltLen": len(base64.b64decode(attrs.get("Backup-Auth-Salt", ""))),
    "macLen": len(base64.b64decode(attrs.get("Backup-Auth-MAC", ""))),
    "keyCheckPresent": bool(attrs.get("Backup-Auth-Key-Check")),
}
print(json.dumps({
    "manifest": summary,
    "files": {
        "valid-v6": {"path": str(OUT / "valid-v6.eblcfg"), "sha256": hashlib.sha256(valid).hexdigest(), "bytes": len(valid)},
        "legacy-v5": {"path": str(OUT / "legacy-v5.eblcfg"), "sha256": hashlib.sha256(legacy).hexdigest(), "bytes": len(legacy)},
        "tampered-v6": {"path": str(OUT / "tampered-v6.eblcfg"), "sha256": hashlib.sha256(tampered).hexdigest(), "bytes": len(tampered)},
    }
}, sort_keys=True))
