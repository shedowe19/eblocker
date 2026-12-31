#!/usr/bin/env python3
"""Independent scanner for diagnostics report anonymization verification (#103).

Stdlib only; does not import product code. Extracts a diagnostics ZIP with
zip-slip and size guards, scans every extracted file byte-wise for synthetic
markers and secret patterns from rules.json, verifies manifest.json schema v2,
per-entry SHA-256 and ZIP CRC, checks the section registry, and scans preview
dumps. Reports counts only (never matched secret values) as JSON and Markdown.

Exit code is non-zero on any marker/secret hit, key-material entry, manifest
or checksum mismatch, or preview leak.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import stat
import sys
import tempfile
import zipfile
import zlib
from pathlib import Path

SCANNER_VERSION = "1.0.0"
DEFAULT_RULES_PATH = Path(__file__).resolve().parent / "rules.json"

ARCHIVE_PREFIX = "eblocker-diagnostics-report/"
README_ENTRY = ARCHIVE_PREFIX + "README.txt"
MANIFEST_ENTRY = ARCHIVE_PREFIX + "manifest.json"
# Entries that must never contain identifiers/markers in any profile, including
# DETAIL (generated metadata plus the design's no-PII entries). Only raw
# collected content entries are exempt from PII-marker enforcement in DETAIL.
DETAIL_MARKER_FREE_ENTRIES = frozenset({
    README_ENTRY,
    MANIFEST_ENTRY,
    ARCHIVE_PREFIX + "netty-pool.txt",
    ARCHIVE_PREFIX + "network-packet-info.log",
})
MANIFEST_SCHEMA_VERSION = 2

MAX_ENTRIES = 2000
MAX_ENTRY_BYTES = 64 * 1024 * 1024
MAX_TOTAL_BYTES = 256 * 1024 * 1024
MAX_COMPRESSION_RATIO = 200

PROFILE_PRESETS = {
    "SHORT": ("MINIMAL", "AGGREGATE"),
    "SUPPORT": ("EXTENDED", "PSEUDONYMIZE"),
    "DETAIL": ("FULL", "NONE"),
}
SECTION_STATUSES = {"INCLUDED", "REDACTED", "SUMMARY", "WITHHELD", "UNCLASSIFIED"}
WITHHELD_REASONS = {"unclassified", "key_material", "withheld", "verification_failed", "pending_redaction"}
MANIFEST_SHA_RE = re.compile(rb'("manifestSha256"\s*:\s*")([0-9a-fA-F]{64})(")')
HEX64_RE = re.compile(r"^[0-9a-fA-F]{64}$")


class ScanError(Exception):
    """Raised for archive, rules or manifest integrity failures."""


def sha256_hex(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def _compile_pattern(entry, default_ignore_case=False, fallback_id=None):
    if isinstance(entry, str):
        regex = entry
        ignore_case = default_ignore_case
        ident = fallback_id
    elif isinstance(entry, dict):
        regex = entry.get("regex")
        ignore_case = bool(entry.get("ignoreCase", default_ignore_case))
        ident = entry.get("id", fallback_id)
    else:
        raise ScanError("invalid pattern entry in rules")
    if not isinstance(regex, str) or not regex:
        raise ScanError("empty regex in rules")
    flags = re.IGNORECASE if ignore_case else 0
    try:
        compiled = re.compile(regex, flags)
    except re.error as exc:
        raise ScanError(f"invalid regex in rules: {exc}") from exc
    return {"id": ident, "regex": regex, "pattern": compiled}


def load_rules(rules_path):
    path = Path(rules_path)
    raw = path.read_bytes()
    try:
        data = json.loads(raw.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ScanError(f"rules file is not valid JSON: {exc}") from exc
    if not isinstance(data, dict):
        raise ScanError("rules root must be an object")

    catch_all = []
    for idx, marker in enumerate(data.get("catchAllMarkers") or []):
        if not isinstance(marker, str) or not marker:
            raise ScanError("invalid catchAllMarkers entry")
        catch_all.append(_compile_pattern(re.escape(marker), False, f"catch_all_{idx}"))

    classes = {}
    marker_classes = data.get("markerClasses")
    if not isinstance(marker_classes, dict) or not marker_classes:
        raise ScanError("rules.markerClasses missing")
    for class_name, spec in marker_classes.items():
        if not isinstance(spec, dict):
            raise ScanError(f"marker class {class_name} must be an object")
        default_ignore = bool(spec.get("ignoreCase", False))
        patterns = []
        for idx, entry in enumerate(spec.get("patterns") or []):
            compiled = _compile_pattern(entry, default_ignore, f"{class_name}_{idx}")
            compiled["id"] = class_name
            patterns.append(compiled)
        if not patterns:
            raise ScanError(f"marker class {class_name} has no patterns")
        classes[class_name] = patterns

    secret_markers = []
    for idx, entry in enumerate(data.get("secretMarkers") or []):
        secret_markers.append(_compile_pattern(entry, False, f"secret_marker_{idx + 1}"))
    secret_patterns = []
    for idx, entry in enumerate(data.get("secretPatterns") or []):
        compiled = _compile_pattern(entry, False, f"secret_pattern_{idx + 1}")
        if not compiled["id"]:
            compiled["id"] = f"secret_pattern_{idx + 1}"
        secret_patterns.append(compiled)
    if not secret_markers and not secret_patterns:
        raise ScanError("rules contain no secret patterns")

    key_spec = data.get("keyFileNamePattern")
    if not isinstance(key_spec, dict) or not key_spec.get("regex"):
        raise ScanError("rules.keyFileNamePattern missing")
    key_file_pattern = _compile_pattern(key_spec, False, "key_file_name")["pattern"]

    allowlisted = data.get("allowlistedRemnants") or {}
    if not isinstance(allowlisted, dict):
        raise ScanError("rules.allowlistedRemnants must be an object")
    for category, values in allowlisted.items():
        if not isinstance(values, list) or not all(isinstance(v, str) and v for v in values):
            raise ScanError(f"invalid allowlistedRemnants category {category}")

    registry = data.get("sectionRegistry") or {}
    if not isinstance(registry, dict):
        raise ScanError("rules.sectionRegistry must be an object")
    exact_ids = set(registry.get("exactIds") or [])
    prefix_ids = list(registry.get("prefixIds") or [])

    return {
        "path": str(path),
        "sha256": sha256_hex(raw),
        "schemaVersion": data.get("schemaVersion"),
        "catchAll": catch_all,
        "classes": classes,
        "secretMarkers": secret_markers,
        "secretPatterns": secret_patterns,
        "keyFileName": key_file_pattern,
        "allowlisted": allowlisted,
        "sectionRegistry": {"exactIds": exact_ids, "prefixIds": prefix_ids},
    }


def _count_matches(compiled, utf8_text, latin1_text):
    count_utf8 = sum(1 for _ in compiled["pattern"].finditer(utf8_text))
    if latin1_text == utf8_text:
        return count_utf8
    count_latin1 = sum(1 for _ in compiled["pattern"].finditer(latin1_text))
    return max(count_utf8, count_latin1)


def _scan_bytes_with_rules(data, rules, enforce_pii_markers):
    utf8_text = data.decode("utf-8", errors="replace")
    latin1_text = data.decode("latin-1")

    marker_hits = {}
    raw_markers_present = {}
    for class_name, patterns in rules["classes"].items():
        total = 0
        for compiled in patterns:
            total += _count_matches(compiled, utf8_text, latin1_text)
        if enforce_pii_markers:
            marker_hits[class_name] = total
            raw_markers_present[class_name] = 0
        else:
            marker_hits[class_name] = 0
            raw_markers_present[class_name] = total

    catch_all_total = sum(
        _count_matches(compiled, utf8_text, latin1_text) for compiled in rules["catchAll"]
    )
    catch_all_hits = catch_all_total if enforce_pii_markers else 0
    raw_catch_all_hits = 0 if enforce_pii_markers else catch_all_total

    secret_hits = {}
    for compiled in rules["secretMarkers"]:
        secret_hits[compiled["id"]] = _count_matches(compiled, utf8_text, latin1_text)
    for compiled in rules["secretPatterns"]:
        secret_hits[compiled["id"]] = (
            secret_hits.get(compiled["id"], 0) + _count_matches(compiled, utf8_text, latin1_text)
        )

    return {
        "marker_hits": marker_hits,
        "raw_markers_present": raw_markers_present,
        "catch_all_hits": catch_all_hits,
        "raw_catch_all_hits": raw_catch_all_hits,
        "secret_hits": secret_hits,
    }


def _empty_scan_acc(rules):
    return {
        "marker_hits": {name: 0 for name in rules["classes"]},
        "raw_markers_present": {name: 0 for name in rules["classes"]},
        "catch_all_hits": 0,
        "raw_catch_all_hits": 0,
        "secret_hits": {
            **{c["id"]: 0 for c in rules["secretMarkers"]},
            **{c["id"]: 0 for c in rules["secretPatterns"]},
        },
    }


def _merge_scan(acc, part):
    for key, value in part["marker_hits"].items():
        acc["marker_hits"][key] = acc["marker_hits"].get(key, 0) + value
    for key, value in part["raw_markers_present"].items():
        acc["raw_markers_present"][key] = acc["raw_markers_present"].get(key, 0) + value
    acc["catch_all_hits"] += part["catch_all_hits"]
    acc["raw_catch_all_hits"] += part["raw_catch_all_hits"]
    for key, value in part["secret_hits"].items():
        acc["secret_hits"][key] = acc["secret_hits"].get(key, 0) + value


def _secret_total(secret_hits):
    return sum(secret_hits.values())


def _validate_zip_entry_name(name):
    if not name:
        raise ScanError("zip-slip guard: empty entry name")
    if "\x00" in name:
        raise ScanError("zip-slip guard: NUL byte in entry name")
    if "\\" in name:
        raise ScanError(f"zip-slip guard: backslash in entry name: {name}")
    if name.startswith("/"):
        raise ScanError(f"zip-slip guard: absolute entry path: {name}")
    if re.match(r"^[A-Za-z]:", name):
        raise ScanError(f"zip-slip guard: drive-qualified entry path: {name}")
    parts = name.split("/")
    check_parts = parts[:-1] if name.endswith("/") else parts
    if any(part in ("", ".", "..") for part in check_parts):
        raise ScanError(f"zip-slip guard: traversal or non-normalized entry path: {name}")


def safe_extract_zip(zip_path, extract_dir):
    """Extract a ZIP with zip-slip, symlink and size guards. Returns {name: bytes}."""
    entries = {}
    metadata = {}
    total_bytes = 0
    try:
        with zipfile.ZipFile(zip_path) as zf:
            infos = zf.infolist()
            if len(infos) > MAX_ENTRIES:
                raise ScanError(f"archive has too many entries: {len(infos)} > {MAX_ENTRIES}")
            base = Path(extract_dir).resolve()
            for info in infos:
                _validate_zip_entry_name(info.filename)
                if info.flag_bits & 0x1:
                    raise ScanError(f"encrypted zip entry not allowed: {info.filename}")
                unix_mode = info.external_attr >> 16
                if stat.S_ISLNK(unix_mode):
                    raise ScanError(f"symlink zip entry not allowed: {info.filename}")
                if info.is_dir():
                    continue
                if info.filename in entries:
                    raise ScanError(f"duplicate zip entry: {info.filename}")
                if info.file_size > MAX_ENTRY_BYTES:
                    raise ScanError(f"zip entry too large: {info.filename} ({info.file_size} bytes)")
                total_bytes += info.file_size
                if total_bytes > MAX_TOTAL_BYTES:
                    raise ScanError(f"archive uncompressed size exceeds {MAX_TOTAL_BYTES} bytes")
                if (
                    info.file_size > 1024 * 1024
                    and info.compress_size > 0
                    and info.file_size > info.compress_size * MAX_COMPRESSION_RATIO
                ):
                    raise ScanError(f"zip entry compression ratio too high: {info.filename}")

                target = (base / info.filename).resolve()
                if target != base and base not in target.parents:
                    raise ScanError(f"zip-slip guard: entry escapes extraction dir: {info.filename}")
                try:
                    data = zf.read(info)
                except zipfile.BadZipFile as exc:
                    raise ScanError(f"CRC/integrity error reading {info.filename}: {exc}") from exc
                except (RuntimeError, NotImplementedError) as exc:
                    raise ScanError(f"cannot read zip entry {info.filename}: {exc}") from exc
                if len(data) != info.file_size:
                    raise ScanError(f"entry size mismatch for {info.filename}")
                actual_crc = zlib.crc32(data) & 0xFFFFFFFF
                if actual_crc != info.CRC:
                    raise ScanError(
                        f"CRC mismatch for {info.filename}: expected {info.CRC:08x}, got {actual_crc:08x}"
                    )
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(data)
                entries[info.filename] = data
                metadata[info.filename] = {
                    "size_bytes": len(data),
                    "sha256": sha256_hex(data),
                    "crc32": f"{info.CRC:08x}",
                }
    except zipfile.BadZipFile as exc:
        raise ScanError(f"not a valid ZIP archive: {exc}") from exc
    if not entries:
        raise ScanError("archive contains no file entries")
    return entries, metadata


def _is_known_section_id(section_id, registry):
    if section_id in registry["exactIds"]:
        return True
    for prefix in registry["prefixIds"]:
        if section_id.startswith(prefix) and len(section_id) > len(prefix):
            return True
    return False


def verify_manifest(entries, expected_profile, rules):
    errors = []
    manifest_info = {
        "present": False,
        "valid": False,
        "schema_version": None,
        "report_id": None,
        "manifest_sha256": None,
        "profile": None,
        "section_count": 0,
        "withheld_count": 0,
        "errors": errors,
    }
    if MANIFEST_ENTRY not in entries:
        errors.append(f"missing {MANIFEST_ENTRY}")
        return manifest_info, None
    manifest_info["present"] = True
    raw = entries[MANIFEST_ENTRY]
    try:
        text = raw.decode("utf-8")
        manifest = json.loads(text)
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        errors.append(f"manifest.json is not valid UTF-8 JSON: {exc}")
        return manifest_info, None
    if not isinstance(manifest, dict):
        errors.append("manifest root is not an object")
        return manifest_info, None

    manifest_info["schema_version"] = manifest.get("schemaVersion")
    manifest_info["report_id"] = manifest.get("reportId")
    manifest_info["manifest_sha256"] = manifest.get("manifestSha256")
    manifest_info["profile"] = manifest.get("profile")

    if manifest.get("schemaVersion") != MANIFEST_SCHEMA_VERSION or type(manifest.get("schemaVersion")) is not int:
        errors.append(f"schemaVersion must be {MANIFEST_SCHEMA_VERSION}")
    if not isinstance(manifest.get("reportId"), str) or not manifest.get("reportId"):
        errors.append("reportId must be a non-empty string")
    if manifest.get("profile") != expected_profile:
        errors.append(f"manifest profile {manifest.get('profile')!r} does not match expected {expected_profile}")
    expected_scope, expected_anon = PROFILE_PRESETS[expected_profile]
    if manifest.get("scope") != expected_scope:
        errors.append(f"scope {manifest.get('scope')!r} does not match profile preset {expected_scope}")
    if manifest.get("anonymization") != expected_anon:
        errors.append(f"anonymization {manifest.get('anonymization')!r} does not match profile preset {expected_anon}")
    if not isinstance(manifest.get("generatedAt"), str) or not manifest.get("generatedAt"):
        errors.append("generatedAt must be a non-empty string")
    manifest_sha = manifest.get("manifestSha256")
    if not isinstance(manifest_sha, str) or not HEX64_RE.match(manifest_sha):
        errors.append("manifestSha256 must be a 64-character hex string")
    else:
        matches = list(MANIFEST_SHA_RE.finditer(raw))
        if len(matches) != 1:
            errors.append("manifestSha256 field not found exactly once in manifest bytes")
        else:
            unsigned = MANIFEST_SHA_RE.sub(
                lambda m: m.group(1) + m.group(3), raw
            )
            computed = hashlib.sha256(unsigned).hexdigest()
            if computed.lower() != manifest_sha.lower():
                errors.append("manifestSha256 mismatch (manifest tampered or hash not computed over empty field)")

    redaction_counts = manifest.get("redactionCounts")
    if not isinstance(redaction_counts, dict):
        errors.append("redactionCounts must be an object")
    else:
        for key, value in redaction_counts.items():
            if not isinstance(key, str) or type(value) is not int or value < 0:
                errors.append(f"invalid redactionCounts entry: {key!r}")
                break

    sections = manifest.get("sections")
    if not isinstance(sections, list) or not sections:
        errors.append("sections must be a non-empty array")
        sections = []
    withheld = manifest.get("withheld")
    if not isinstance(withheld, list):
        errors.append("withheld must be an array")
        withheld = []

    manifest_info["section_count"] = len(sections)
    manifest_info["withheld_count"] = len(withheld)

    section_paths = set()
    withheld_section_paths = set()
    readme_found = False

    for section in sections:
        if not isinstance(section, dict):
            errors.append("section entry is not an object")
            continue
        section_id = section.get("id")
        entry_path = section.get("entryPath")
        status = section.get("status")
        if not isinstance(section_id, str) or not section_id:
            errors.append("section id missing")
            continue
        if not _is_known_section_id(section_id, rules["sectionRegistry"]):
            errors.append(f"section id not in section registry: {section_id}")
        if not isinstance(entry_path, str) or not entry_path.startswith(ARCHIVE_PREFIX):
            errors.append(f"invalid section entryPath: {entry_path!r}")
            continue
        if entry_path == MANIFEST_ENTRY:
            errors.append("manifest.json must not be listed in sections")
        if entry_path in section_paths:
            errors.append(f"duplicate section entryPath: {entry_path}")
        section_paths.add(entry_path)
        if not isinstance(section.get("title"), str):
            errors.append(f"section {entry_path} title missing")
        if status not in SECTION_STATUSES:
            errors.append(f"section {entry_path} has invalid status {status!r}")
        size = section.get("bytes")
        if type(size) is not int or size < 0:
            errors.append(f"section {entry_path} bytes invalid")
        redactions = section.get("redactions")
        if not isinstance(redactions, dict) or any(
            not isinstance(k, str) or type(v) is not int or v < 0 for k, v in redactions.items()
        ):
            errors.append(f"section {entry_path} redactions invalid")
        withheld_count = section.get("withheldCount")
        if type(withheld_count) is not int or withheld_count < 0:
            errors.append(f"section {entry_path} withheldCount invalid")

        if entry_path == README_ENTRY:
            readme_found = True
            if status == "WITHHELD":
                errors.append("README section must not be withheld")
        if status == "WITHHELD":
            withheld_section_paths.add(entry_path)
            if entry_path in entries:
                errors.append(f"withheld entry present in archive: {entry_path}")
            if size != 0:
                errors.append(f"withheld section bytes must be 0: {entry_path}")
            if section.get("sha256") not in (None, ""):
                errors.append(f"withheld section sha256 must be null/empty: {entry_path}")
            if type(withheld_count) is not int or withheld_count < 1:
                errors.append(f"withheld section must have withheldCount >= 1: {entry_path}")
            if not any(
                isinstance(w, dict) and w.get("entryPath") == entry_path for w in withheld
            ):
                errors.append(f"withheld section missing withheld[] reason: {entry_path}")
        else:
            if entry_path not in entries:
                errors.append(f"included section missing from archive: {entry_path}")
            else:
                data = entries[entry_path]
                if size != len(data):
                    errors.append(f"section bytes mismatch for {entry_path}: manifest {size}, actual {len(data)}")
                section_sha = section.get("sha256")
                actual_sha = sha256_hex(data)
                if not isinstance(section_sha, str) or section_sha.lower() != actual_sha:
                    errors.append(f"SHA-256 mismatch for {entry_path}")
            if withheld_count != 0:
                errors.append(f"included section must have withheldCount 0: {entry_path}")
            if status == "UNCLASSIFIED" and expected_profile != "DETAIL":
                errors.append(f"UNCLASSIFIED section included in {expected_profile}: {entry_path}")
            if section_id.startswith("unclassified:") and expected_profile != "DETAIL":
                errors.append(f"unclassified entry included in {expected_profile}: {entry_path}")
            if expected_profile == "DETAIL" and status == "UNCLASSIFIED" and section_id.startswith("unclassified:"):
                pass
            elif section_id.startswith("unclassified:") and status != "UNCLASSIFIED" and expected_profile == "DETAIL":
                errors.append(f"DETAIL unclassified entry has status {status!r}: {entry_path}")

    if not readme_found:
        errors.append("README section not listed in manifest")
    if README_ENTRY not in entries:
        errors.append(f"missing {README_ENTRY}")

    for entry_name in entries:
        if entry_name == MANIFEST_ENTRY:
            continue
        if not entry_name.startswith(ARCHIVE_PREFIX):
            errors.append(f"archive entry outside prefix: {entry_name}")
        if entry_name not in section_paths:
            errors.append(f"archive entry not registered in manifest sections: {entry_name}")

    withheld_paths = set()
    for item in withheld:
        if not isinstance(item, dict):
            errors.append("withheld entry is not an object")
            continue
        section_id = item.get("sectionId")
        entry_path = item.get("entryPath")
        reason = item.get("reason")
        if not isinstance(section_id, str) or not section_id:
            errors.append("withheld entry missing sectionId")
        if not isinstance(entry_path, str) or entry_path not in section_paths:
            errors.append(f"withheld entry references unknown section path: {entry_path!r}")
        if entry_path in withheld_paths:
            errors.append(f"duplicate withheld entry for {entry_path}")
        withheld_paths.add(entry_path)
        if reason not in WITHHELD_REASONS:
            errors.append(f"withheld entry has invalid reason {reason!r}: {entry_path}")
        if entry_path in entries:
            errors.append(f"withheld entry content present in archive: {entry_path}")
    for path in withheld_section_paths:
        if path not in withheld_paths:
            errors.append(f"withheld section has no withheld[] entry: {path}")

    manifest_info["valid"] = not errors
    return manifest_info, manifest


def scan_archive(zip_path, rules, expected_profile, preview_path=None):
    failures = []
    result = {
        "profile": expected_profile,
        "marker_policy": "raw_expected" if expected_profile == "DETAIL" else "zero_required",
        "archive": {
            "path": str(zip_path),
            "sha256": None,
            "size_bytes": None,
            "entry_count": 0,
            "total_uncompressed_bytes": 0,
        },
        "manifest": {
            "present": False,
            "valid": False,
            "schema_version": None,
            "report_id": None,
            "manifest_sha256": None,
            "profile": None,
            "section_count": 0,
            "withheld_count": 0,
            "errors": [],
        },
        "marker_policy_note": (
            "DETAIL: raw collected content is exempt from PII-marker enforcement; "
            "README.txt, manifest.json, netty-pool.txt, network-packet-info.log and "
            "entry names are always marker-scanned and enforced"
            if expected_profile == "DETAIL" else
            "all entries, entry names and previews must contain zero markers"
        ),
        "marker_hits": {name: 0 for name in rules["classes"]},
        "catch_all_hits": 0,
        "raw_catch_all_hits": 0,
        "raw_markers_present": {name: 0 for name in rules["classes"]},
        "secret_hits": {
            **{c["id"]: 0 for c in rules["secretMarkers"]},
            **{c["id"]: 0 for c in rules["secretPatterns"]},
        },
        "secret_hit_total": 0,
        "key_file_hits": [],
        "allowlisted_remnants": {},
        "withheld": [],
        "preview": None,
        "verdict": "FAIL",
        "failures": failures,
    }

    path = Path(zip_path)
    if not path.is_file():
        failures.append(f"archive not found: {zip_path}")
        result["marker_policy"] = "raw_expected" if expected_profile == "DETAIL" else "zero_required"
        if preview_path:
            result["preview"] = _scan_preview(Path(preview_path), rules, expected_profile, None)
            if result["preview"]["verdict"] != "PASS":
                failures.append("preview dump scan failed")
        return result

    raw_archive = path.read_bytes()
    result["archive"]["sha256"] = sha256_hex(raw_archive)
    result["archive"]["size_bytes"] = len(raw_archive)

    try:
        with tempfile.TemporaryDirectory(prefix="diag-scan-") as tmp:
            entries, metadata = safe_extract_zip(path, tmp)
            total = sum(len(data) for data in entries.values())
            result["archive"]["entry_count"] = len(entries)
            result["archive"]["total_uncompressed_bytes"] = total
            result["files"] = [
                {"path": name, **metadata[name], "sha256": metadata[name]["sha256"]}
                for name in sorted(metadata)
            ]
            manifest_info, manifest = verify_manifest(entries, expected_profile, rules)
            result["manifest"] = manifest_info
            if manifest_info["errors"]:
                failures.extend(f"manifest: {err}" for err in manifest_info["errors"])
            if isinstance(manifest, dict) and isinstance(manifest.get("withheld"), list):
                for item in manifest["withheld"]:
                    if isinstance(item, dict):
                        result["withheld"].append(
                            {
                                "entryPath": item.get("entryPath"),
                                "reason": item.get("reason"),
                                "sectionId": item.get("sectionId"),
                            }
                        )

            profile_enforces_pii = expected_profile != "DETAIL"
            acc = _empty_scan_acc(rules)
            key_hits = []
            for name, data in entries.items():
                # Entry names must never contain markers/secrets, even in DETAIL.
                name_scan = _scan_bytes_with_rules(name.encode("utf-8", errors="replace"), rules, True)
                _merge_scan(acc, name_scan)
                enforce_entry_pii = profile_enforces_pii or name in DETAIL_MARKER_FREE_ENTRIES
                file_scan = _scan_bytes_with_rules(data, rules, enforce_entry_pii)
                _merge_scan(acc, file_scan)
                if rules["keyFileName"].search(name):
                    key_hits.append(name)
            result["marker_hits"] = acc["marker_hits"]
            result["raw_markers_present"] = acc["raw_markers_present"]
            result["catch_all_hits"] = acc["catch_all_hits"]
            result["raw_catch_all_hits"] = acc["raw_catch_all_hits"]
            result["secret_hits"] = acc["secret_hits"]
            result["secret_hit_total"] = _secret_total(acc["secret_hits"])
            result["key_file_hits"] = sorted(set(key_hits))

            # Allowlisted remnant counts (informational; never matched as leaks).
            remnant_counts = {}
            for category, values in rules["allowlisted"].items():
                found = {}
                for value in values:
                    count = 0
                    for data in entries.values():
                        count += data.decode("utf-8", errors="replace").count(value)
                    if count:
                        found[value] = count
                if found:
                    remnant_counts[category] = found
            result["allowlisted_remnants"] = remnant_counts

            for class_name, count in result["marker_hits"].items():
                if count:
                    failures.append(f"marker hits for class {class_name}: {count}")
            if result["catch_all_hits"]:
                failures.append(f"catch-all marker hits: {result['catch_all_hits']}")
            if result["secret_hit_total"]:
                hit_ids = [f"{k}={v}" for k, v in sorted(result["secret_hits"].items()) if v]
                failures.append("secret pattern hits: " + ", ".join(hit_ids))
            if result["key_file_hits"]:
                failures.append("key-material file entries present: " + ", ".join(result["key_file_hits"]))

            preview_file = Path(preview_path) if preview_path else None
            result["preview"] = _scan_preview(preview_file, rules, expected_profile, manifest)
            if result["preview"] is not None and result["preview"]["verdict"] != "PASS":
                failures.append("preview dump scan failed")
                failures.extend(f"preview: {err}" for err in result["preview"]["errors"])
    except (ScanError, OSError, ValueError) as exc:
        failures.append(str(exc))
        result["manifest"]["errors"].append(str(exc))

    result["verdict"] = "PASS" if not failures else "FAIL"
    return result


def _scan_preview(preview_path, rules, expected_profile, archive_manifest):
    if preview_path is None:
        return None
    preview = {
        "path": str(preview_path),
        "sha256": None,
        "size_bytes": None,
        "valid": False,
        "errors": [],
        "marker_hits": {name: 0 for name in rules["classes"]},
        "catch_all_hits": 0,
        "raw_catch_all_hits": 0,
        "secret_hits": {
            **{c["id"]: 0 for c in rules["secretMarkers"]},
            **{c["id"]: 0 for c in rules["secretPatterns"]},
        },
        "secret_hit_total": 0,
        "allowlisted_remnants": {},
        "verdict": "FAIL",
    }
    errors = preview["errors"]
    if not preview_path.is_file():
        errors.append(f"preview dump not found: {preview_path}")
        return preview
    raw = preview_path.read_bytes()
    preview["sha256"] = sha256_hex(raw)
    preview["size_bytes"] = len(raw)
    try:
        data = json.loads(raw.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        errors.append(f"preview dump is not valid UTF-8 JSON: {exc}")
        data = None
    if isinstance(data, dict):
        if data.get("profile") != expected_profile:
            errors.append(f"preview profile {data.get('profile')!r} does not match {expected_profile}")
        if not isinstance(data.get("jobId"), str) or not data.get("jobId"):
            errors.append("preview jobId missing")
        if data.get("state") != "FINISHED":
            errors.append(f"preview state is not FINISHED: {data.get('state')!r}")
        if not isinstance(data.get("manifest"), dict):
            errors.append("preview manifest missing")
        elif isinstance(archive_manifest, dict):
            preview_sha = data["manifest"].get("manifestSha256")
            if preview_sha != archive_manifest.get("manifestSha256"):
                errors.append("preview manifestSha256 does not match archive manifest")
        if not isinstance(data.get("snippets"), list):
            errors.append("preview snippets missing")
        if not isinstance(data.get("warnings"), list):
            errors.append("preview warnings missing")
        preview["valid"] = not errors
    elif data is not None:
        errors.append("preview dump root is not an object")

    # Preview is always pre-redacted/metadata-only, even for DETAIL.
    scan = _scan_bytes_with_rules(raw, rules, enforce_pii_markers=True)
    preview["marker_hits"] = scan["marker_hits"]
    preview["catch_all_hits"] = scan["catch_all_hits"]
    preview["raw_catch_all_hits"] = scan["raw_catch_all_hits"]
    preview["secret_hits"] = scan["secret_hits"]
    preview["secret_hit_total"] = _secret_total(scan["secret_hits"])

    remnant_counts = {}
    text = raw.decode("utf-8", errors="replace")
    for category, values in rules["allowlisted"].items():
        found = {}
        for value in values:
            count = text.count(value)
            if count:
                found[value] = count
        if found:
            remnant_counts[category] = found
    preview["allowlisted_remnants"] = remnant_counts

    for class_name, count in preview["marker_hits"].items():
        if count:
            errors.append(f"marker hits for class {class_name}: {count}")
    if preview["catch_all_hits"]:
        errors.append(f"catch-all marker hits: {preview['catch_all_hits']}")
    if preview["secret_hit_total"]:
        hit_ids = [f"{k}={v}" for k, v in sorted(preview["secret_hits"].items()) if v]
        errors.append("secret pattern hits: " + ", ".join(hit_ids))
    preview["verdict"] = "PASS" if not errors else "FAIL"
    return preview


def _build_report(results, rules):
    overall = "PASS"
    for result in results.values():
        if result.get("verdict") != "PASS":
            overall = "FAIL"
            break
    return {
        "scanner_version": SCANNER_VERSION,
        "rules": {
            "path": rules["path"],
            "sha256": rules["sha256"],
            "schema_version": rules["schemaVersion"],
        },
        "overall_verdict": overall,
        "profiles": results,
    }


def render_markdown(report):
    lines = []
    lines.append("# Diagnostics Anonymization Scan Report")
    lines.append("")
    lines.append(f"- Scanner version: `{report['scanner_version']}`")
    lines.append(f"- Rules file: `{report['rules']['path']}`")
    lines.append(f"- Rules SHA-256: `{report['rules']['sha256']}`")
    lines.append(f"- Overall verdict: **{report['overall_verdict']}**")
    lines.append("")
    lines.append("| Profile | Entries | Uncompressed bytes | Enforced marker hits (must be 0) | Raw/informational occurrences (DETAIL only) | Secret hits | Key files | Withheld | Preview | Verdict |")
    lines.append("| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- | --- |")
    for profile in ("SHORT", "SUPPORT", "DETAIL"):
        result = report["profiles"].get(profile)
        if not result:
            continue
        marker_total = sum(result["marker_hits"].values()) + result["catch_all_hits"]
        raw_marker_total = sum(result["raw_markers_present"].values()) + result.get("raw_catch_all_hits", 0)
        preview = result.get("preview")
        preview_verdict = preview["verdict"] if preview else "not scanned"
        lines.append(
            "| {profile} | {entries} | {bytes} | {markers} | {raw} | {secrets} | {keys} | {withheld} | {preview} | **{verdict}** |".format(
                profile=profile,
                entries=result["archive"]["entry_count"],
                bytes=result["archive"]["total_uncompressed_bytes"],
                markers=marker_total,
                raw=raw_marker_total,
                secrets=result["secret_hit_total"],
                keys=len(result["key_file_hits"]),
                withheld=len(result["withheld"]),
                preview=preview_verdict,
                verdict=result["verdict"],
            )
        )
    lines.append("")
    for profile in ("SHORT", "SUPPORT", "DETAIL"):
        result = report["profiles"].get(profile)
        if not result:
            continue
        lines.append(f"## {profile}")
        lines.append("")
        lines.append(f"- Archive: `{result['archive']['path']}`")
        if result["archive"]["sha256"]:
            lines.append(f"- Archive SHA-256: `{result['archive']['sha256']}`")
        lines.append(f"- Archive size: {result['archive']['size_bytes']} bytes compressed, "
                     f"{result['archive']['total_uncompressed_bytes']} bytes extracted, "
                     f"{result['archive']['entry_count']} entries")
        lines.append(f"- Marker policy: {result['marker_policy']}")
        if result.get("marker_policy_note"):
            lines.append(f"- Marker policy detail: {result['marker_policy_note']}")
        lines.append(f"- Manifest schema: {result['manifest'].get('schema_version')} "
                     f"(valid={result['manifest'].get('valid')}, reportId={result['manifest'].get('report_id')})")
        lines.append(f"- Withheld entries: {len(result['withheld'])}")
        lines.append("")
        lines.append("### Enforced marker hits per class (must be 0)")
        lines.append("")
        lines.append("| Class | Enforced marker hits | Raw/informational occurrences (DETAIL only) |")
        lines.append("| --- | ---: | ---: |")
        for class_name in result["marker_hits"]:
            lines.append(
                f"| {class_name} | {result['marker_hits'][class_name]} | "
                f"{result['raw_markers_present'].get(class_name, 0)} |"
            )
        lines.append(
            f"| catch_all | {result['catch_all_hits']} | {result.get('raw_catch_all_hits', 0)} |"
        )
        lines.append("")
        lines.append("### Secret hits")
        lines.append("")
        lines.append("| Pattern | Hits |")
        lines.append("| --- | ---: |")
        for pattern_id, count in sorted(result["secret_hits"].items()):
            lines.append(f"| {pattern_id} | {count} |")
        lines.append("")
        lines.append(f"- Secret hit total: {result['secret_hit_total']}")
        lines.append(f"- Key-material file entries: {result['key_file_hits'] or 'none'}")
        lines.append("")
        lines.append("### Allowlisted remnants (informational)")
        lines.append("")
        if result["allowlisted_remnants"]:
            for category, values in sorted(result["allowlisted_remnants"].items()):
                parts = ", ".join(f"`{value}`={count}" for value, count in sorted(values.items()))
                lines.append(f"- {category}: {parts}")
        else:
            lines.append("- none found")
        lines.append("")
        lines.append("### Withheld entries")
        lines.append("")
        if result["withheld"]:
            lines.append("| Entry | Reason |")
            lines.append("| --- | --- |")
            for item in result["withheld"]:
                lines.append(f"| {item.get('entryPath')} | {item.get('reason')} |")
        else:
            lines.append("- none")
        lines.append("")
        preview = result.get("preview")
        if preview:
            lines.append("### Preview dump scan")
            lines.append("")
            lines.append(f"- Path: `{preview['path']}`")
            lines.append(f"- SHA-256: `{preview['sha256']}`")
            lines.append(f"- Valid structure: {preview['valid']}")
            lines.append(f"- Enforced marker hits: {sum(preview['marker_hits'].values())} (+ catch-all {preview['catch_all_hits']})")
            lines.append(f"- Secret hits: {preview['secret_hit_total']}")
            lines.append(f"- Verdict: **{preview['verdict']}**")
            lines.append("")
        if result["failures"]:
            lines.append("### Failures")
            lines.append("")
            for failure in result["failures"]:
                lines.append(f"- {failure}")
            lines.append("")
    return "\n".join(lines).rstrip() + "\n"


def _write_text(path, content):
    target = Path(path)
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(content, encoding="utf-8")


def run_single(rules, profile, archive, preview=None):
    result = scan_archive(archive, rules, profile, preview)
    return _build_report({profile: result}, rules)


def run_export_dir(rules, export_dir):
    export = Path(export_dir)
    results = {}
    for profile in ("SHORT", "SUPPORT", "DETAIL"):
        archive = export / f"{profile}.zip"
        preview = export / f"preview-{profile}.json"
        if not archive.is_file():
            result = {
                "profile": profile,
                "marker_policy": "raw_expected" if profile == "DETAIL" else "zero_required",
                "archive": {
                    "path": str(archive),
                    "sha256": None,
                    "size_bytes": None,
                    "entry_count": 0,
                    "total_uncompressed_bytes": 0,
                },
                "manifest": {"present": False, "valid": False, "errors": ["archive missing"],
                             "schema_version": None, "report_id": None, "manifest_sha256": None,
                             "profile": None, "section_count": 0, "withheld_count": 0},
                "marker_hits": {name: 0 for name in rules["classes"]},
                "catch_all_hits": 0,
                "raw_catch_all_hits": 0,
                "raw_markers_present": {name: 0 for name in rules["classes"]},
                "secret_hits": {}, "secret_hit_total": 0, "key_file_hits": [],
                "allowlisted_remnants": {}, "withheld": [], "preview": None,
                "verdict": "FAIL", "failures": [f"missing archive: {archive}"],
            }
            if not preview.is_file():
                result["failures"].append(f"missing preview dump: {preview}")
            results[profile] = result
            continue
        results[profile] = scan_archive(archive, rules, profile, preview)
    return _build_report(results, rules)


def main(argv=None):
    parser = argparse.ArgumentParser(description="Scan diagnostics report archives for leaked markers/secrets.")
    parser.add_argument("archive", nargs="?", help="Diagnostics ZIP archive (single-profile mode)")
    parser.add_argument("--rules", default=str(DEFAULT_RULES_PATH), help="Path to rules.json")
    parser.add_argument("--profile", choices=sorted(PROFILE_PRESETS), help="Profile for single archive")
    parser.add_argument("--preview", help="Preview dump JSON to scan alongside the archive")
    parser.add_argument("--export-dir", help="Directory containing SHORT/SUPPORT/DETAIL.zip and preview-*.json")
    parser.add_argument("--report-dir", help="Write scan-report.json and scan-report.md here (export-dir mode)")
    parser.add_argument("--json-out", help="Write JSON report to this path (single mode)")
    parser.add_argument("--md-out", help="Write Markdown report to this path (single mode)")
    parser.add_argument("--quiet", action="store_true", help="Do not print the Markdown report to stdout")
    args = parser.parse_args(argv)

    exit_code = 1
    try:
        rules = load_rules(args.rules)
        if args.export_dir:
            report = run_export_dir(rules, args.export_dir)
            report_dir = Path(args.report_dir) if args.report_dir else Path(args.export_dir)
            json_path = report_dir / "scan-report.json"
            md_path = report_dir / "scan-report.md"
            _write_text(json_path, json.dumps(report, indent=2, sort_keys=False) + "\n")
            _write_text(md_path, render_markdown(report))
            if not args.quiet:
                print(render_markdown(report))
            print(f"scan_archive: overall_verdict={report['overall_verdict']} json={json_path} md={md_path}")
        else:
            if not args.archive or not args.profile:
                parser.error("single mode requires ARCHIVE and --profile (or use --export-dir)")
            report = run_single(rules, args.profile, args.archive, args.preview)
            if args.json_out:
                _write_text(args.json_out, json.dumps(report, indent=2, sort_keys=False) + "\n")
            if args.md_out:
                _write_text(args.md_out, render_markdown(report))
            if not args.quiet:
                print(render_markdown(report))
            print(f"scan_archive: profile={args.profile} verdict={report['overall_verdict']}")
        exit_code = 0 if report["overall_verdict"] == "PASS" else 1
    except ScanError as exc:
        print(f"scan_archive: error: {exc}", file=sys.stderr)
        exit_code = 2
    return exit_code


if __name__ == "__main__":
    sys.exit(main())
