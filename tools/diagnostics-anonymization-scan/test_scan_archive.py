#!/usr/bin/env python3
"""Self-tests for the independent diagnostics anonymization scanner (stdlib unittest only)."""

import hashlib
import json
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import scan_archive  # noqa: E402

RULES_PATH = Path(__file__).resolve().parent / "rules.json"
PREFIX = "eblocker-diagnostics-report/"
README_PATH = PREFIX + "README.txt"
STATUS_PATH = PREFIX + "eblocker-status.log"
MANIFEST_PATH = PREFIX + "manifest.json"
PRESETS = {
    "SHORT": ("MINIMAL", "AGGREGATE"),
    "SUPPORT": ("EXTENDED", "PSEUDONYMIZE"),
    "DETAIL": ("FULL", "NONE"),
}


def sha256_hex(data):
    return hashlib.sha256(data).hexdigest()


def make_manifest_bytes(profile, entries, withheld=None, section_overrides=None,
                        extra_sections=None, extra_manifest_fields=None):
    """Build a valid schema v2 manifest matching entries ({entryPath: bytes})."""
    section_defs = [
        ("readme", "Report README", README_PATH),
        ("status", "eBlocker status log", STATUS_PATH),
    ]
    if extra_sections:
        section_defs.extend(extra_sections)
    sections = []
    for section_def in section_defs:
        if len(section_def) == 4:
            section_id, title, entry_path, forced_status = section_def
        else:
            section_id, title, entry_path = section_def
            forced_status = None
        data = entries.get(entry_path)
        status = forced_status or ("INCLUDED" if data is not None else "WITHHELD")
        section = {
            "id": section_id,
            "title": title,
            "entryPath": entry_path,
            "bytes": len(data) if data is not None else 0,
            "status": status,
            "sha256": sha256_hex(data) if data is not None else None,
            "redactions": {},
            "withheldCount": 0 if data is not None else 1,
        }
        if section_overrides and entry_path in section_overrides:
            section.update(section_overrides[entry_path])
        sections.append(section)
    scope, anon = PRESETS[profile]
    manifest = {
        "schemaVersion": 2,
        "reportId": "scan-test-report",
        "profile": profile,
        "scope": scope,
        "anonymization": anon,
        "generatedAt": "2026-12-31T12:00:00Z",
        "manifestSha256": "",
        "sections": sections,
        "redactionCounts": {"secrets": 0},
        "withheld": withheld or [],
    }
    if extra_manifest_fields:
        manifest.update(extra_manifest_fields)
    unsigned = json.dumps(manifest, separators=(",", ":")).encode("utf-8")
    manifest["manifestSha256"] = sha256_hex(unsigned)
    return json.dumps(manifest, separators=(",", ":")).encode("utf-8")


def write_archive(path, profile, entries, manifest_bytes=None, compression=zipfile.ZIP_DEFLATED):
    if manifest_bytes is None:
        manifest_bytes = make_manifest_bytes(profile, entries)
    all_entries = dict(entries)
    all_entries[MANIFEST_PATH] = manifest_bytes
    with zipfile.ZipFile(path, "w", compression) as zf:
        for name, data in all_entries.items():
            zf.writestr(name, data)
    return path


def default_entries(profile="SHORT"):
    return {
        README_PATH: f"eBlocker diagnostics report profile {profile} version 4.6.14\n".encode("utf-8"),
        STATUS_PATH: f"summary: eblocker-status.log\nprofile: {profile}\nversion: 4.6.14\n".encode("utf-8"),
    }


def write_preview(path, profile, manifest_bytes, extra_text=""):
    manifest = json.loads(manifest_bytes.decode("utf-8"))
    preview = {
        "jobId": "job-1",
        "profile": profile,
        "state": "FINISHED",
        "sizeBytes": 123,
        "fileCount": 3,
        "manifest": manifest,
        "snippets": [{"id": "overview", "title": "Report overview", "content": "version 4.6.14" + extra_text,
                      "truncated": False}],
        "warnings": [],
    }
    path.write_text(json.dumps(preview), encoding="utf-8")
    return path


class ScanArchiveTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.rules = scan_archive.load_rules(RULES_PATH)

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(prefix="scan-test-")
        self.dir = Path(self.tmp.name)

    def tearDown(self):
        self.tmp.cleanup()

    def test_valid_archive_and_preview_pass(self):
        entries = default_entries("SHORT")
        archive = write_archive(self.dir / "SHORT.zip", "SHORT", entries)
        manifest_bytes = None
        with zipfile.ZipFile(archive) as zf:
            manifest_bytes = zf.read(MANIFEST_PATH)
        preview = write_preview(self.dir / "preview-SHORT.json", "SHORT", manifest_bytes)

        result = scan_archive.scan_archive(archive, self.rules, "SHORT", preview)
        self.assertEqual("PASS", result["verdict"], result["failures"])
        self.assertEqual(3, result["archive"]["entry_count"])
        self.assertEqual(0, sum(result["marker_hits"].values()))
        self.assertEqual(0, result["catch_all_hits"])
        self.assertEqual(0, result["secret_hit_total"])
        self.assertEqual([], result["key_file_hits"])
        self.assertTrue(result["manifest"]["valid"], result["manifest"]["errors"])
        self.assertIn("version", result["allowlisted_remnants"])
        self.assertEqual("PASS", result["preview"]["verdict"], result["preview"]["errors"])

        json_out = self.dir / "out.json"
        md_out = self.dir / "out.md"
        code = scan_archive.main([
            "--rules", str(RULES_PATH), "--profile", "SHORT",
            str(archive), "--preview", str(preview),
            "--json-out", str(json_out), "--md-out", str(md_out), "--quiet",
        ])
        self.assertEqual(0, code)
        data = json.loads(json_out.read_text(encoding="utf-8"))
        self.assertEqual("PASS", data["overall_verdict"])
        self.assertIn("Diagnostics Anonymization Scan Report", md_out.read_text(encoding="utf-8"))

    def test_export_dir_mode_scans_all_profiles_and_reports(self):
        export_dir = self.dir / "export"
        export_dir.mkdir()
        for profile in ("SHORT", "SUPPORT", "DETAIL"):
            entries = default_entries(profile)
            if profile == "DETAIL":
                entries[STATUS_PATH] = b"raw status 203.0.113.17 EBMARK-Device-Laptop-Alice\n"
            manifest_bytes = make_manifest_bytes(profile, entries)
            write_archive(export_dir / f"{profile}.zip", profile, entries, manifest_bytes)
            write_preview(export_dir / f"preview-{profile}.json", profile, manifest_bytes)
        report_dir = self.dir / "report"
        code = scan_archive.main([
            "--rules", str(RULES_PATH), "--export-dir", str(export_dir),
            "--report-dir", str(report_dir), "--quiet",
        ])
        self.assertEqual(0, code)
        report = json.loads((report_dir / "scan-report.json").read_text(encoding="utf-8"))
        self.assertEqual("PASS", report["overall_verdict"])
        self.assertEqual(3, len(report["profiles"]))
        self.assertGreater(report["profiles"]["DETAIL"]["raw_markers_present"]["ipv4"], 0)
        self.assertEqual(0, sum(report["profiles"]["DETAIL"]["marker_hits"].values()))
        self.assertTrue((report_dir / "scan-report.md").is_file())

    def test_markers_and_secrets_fail_short(self):
        entries = default_entries("SHORT")
        entries[STATUS_PATH] = (
            b"leak EBMARK-Device-Laptop-Alice 203.0.113.17 "
            b"Authorization: Bearer EBMARK-BEARER-TOKEN password=EBMARK-PW\n"
        )
        archive = write_archive(self.dir / "SHORT-leak.zip", "SHORT", entries)
        result = scan_archive.scan_archive(archive, self.rules, "SHORT")
        self.assertEqual("FAIL", result["verdict"])
        self.assertGreater(result["marker_hits"]["names"], 0)
        self.assertGreater(result["marker_hits"]["ipv4"], 0)
        self.assertGreater(result["catch_all_hits"], 0)
        self.assertGreater(result["secret_hit_total"], 0)
        code = scan_archive.main(["--rules", str(RULES_PATH), "--profile", "SHORT",
                                  str(archive), "--quiet"])
        self.assertEqual(1, code)

    def test_secret_rules_ignore_prose_but_catch_credentials(self):
        compiled = self.rules["secretPatterns"] + self.rules["secretMarkers"]
        prose_cases = [
            "2026-12-31T12:00:02 warn Basic authentication.",
            "Basic authentication.",
            "Basic configuration.",
            "Basic connectivity.",
            "Bearer documentation.",
            "Bearer provisioning.",
            "Basic /usr/share/eblocker/config",
            "Bearer token",
            "Basic auth",
            "Bearer authentication.",
            "Basic credentials required",
            "Basic authorization failed",
            "Bearer scheme supported",
            "Basic misconfiguration.",
            "Bearer misconfiguration.",
            "Basic interoperability.",
            "Bearer misinterpretation.",
            "Basic configuration-file.",
            "Basic configuration-based login.",
            "Basic authentication-backend.",
            "Bearer authorization-header.",
            "Bearer tokens-are-required.",
        ]
        for prose in prose_cases:
            hits = [rule["id"] for rule in compiled if rule["pattern"].search(prose)]
            self.assertEqual([], hits, f"false positive on prose {prose!r}: {hits}")

        credential_cases = [
            "Authorization: Bearer EBMARK-BEARER-TOKEN",
            "Authorization: Bearer token-abc123456789",
            "Authorization: Bearer auth-token-abcdef123456",
            "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.sig",
            "Authorization: Basic dXNlcjpwYXNzd29yZA==",
            "inline Bearer AbCdEf1234567890",
            "inline Basic dXNlcjpwYXNz",
            "inline Bearer abcdef1234567890",
            "Authorization: Bearer abcdefghijklmnop",
            "Bearer auth-token-abcdef123456",
            "Bearer error-abc123456789",
            "Bearer required-xyz123456789",
            "Bearer scheme-abc123456789",
            "standalone eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.sig",
            "password=changeme",
            "API_KEY=example",
            "secret=value",
            "password=Hunter2Secret",
        ]
        for credential in credential_cases:
            hits = [rule["id"] for rule in compiled if rule["pattern"].search(credential)]
            self.assertTrue(hits, f"credential not detected: {credential!r}")

        prose_entries = default_entries("DETAIL")
        prose_entries[STATUS_PATH] = (
            b"raw log line: Basic authentication.\n"
            b"raw log line: Bearer token and Basic auth.\n"
        )
        archive = write_archive(self.dir / "DETAIL-prose.zip", "DETAIL", prose_entries)
        result = scan_archive.scan_archive(archive, self.rules, "DETAIL")
        self.assertEqual("PASS", result["verdict"], result["failures"])
        self.assertEqual(0, result["secret_hit_total"])

        leak_entries = default_entries("DETAIL")
        leak_entries[STATUS_PATH] = b"raw log line: Authorization: Bearer opaqueToken1234567890\n"
        archive = write_archive(self.dir / "DETAIL-bearer-leak.zip", "DETAIL", leak_entries)
        result = scan_archive.scan_archive(archive, self.rules, "DETAIL")
        self.assertEqual("FAIL", result["verdict"])
        self.assertGreater(result["secret_hit_total"], 0)

    def test_detail_raw_pii_allowed_but_secrets_fail(self):
        entries = default_entries("DETAIL")
        entries[STATUS_PATH] = b"raw 203.0.113.17 EBMARK-Device-Laptop-Alice 02:1a:2b:3c:4d:5e\n"
        archive = write_archive(self.dir / "DETAIL.zip", "DETAIL", entries)
        result = scan_archive.scan_archive(archive, self.rules, "DETAIL")
        self.assertEqual("PASS", result["verdict"], result["failures"])
        self.assertGreater(result["raw_markers_present"]["ipv4"], 0)
        self.assertGreater(result["raw_markers_present"]["names"], 0)
        self.assertGreater(result["raw_markers_present"]["mac_bssid"], 0)
        self.assertEqual(0, sum(result["marker_hits"].values()))
        self.assertEqual(0, result["catch_all_hits"])
        self.assertGreater(result["raw_catch_all_hits"], 0)

        entries[STATUS_PATH] = b"raw 203.0.113.17 password=EBMARK-PW\n"
        archive = write_archive(self.dir / "DETAIL-secret.zip", "DETAIL", entries)
        result = scan_archive.scan_archive(archive, self.rules, "DETAIL")
        self.assertEqual("FAIL", result["verdict"])
        self.assertGreater(result["secret_hit_total"], 0)

    def test_manifest_tamper_detected(self):
        entries = default_entries("SHORT")
        archive = write_archive(self.dir / "SHORT.zip", "SHORT", entries)
        with zipfile.ZipFile(archive) as zf:
            manifest = json.loads(zf.read(MANIFEST_PATH).decode("utf-8"))
        manifest["generatedAt"] = "2026-12-31T12:00:01Z"
        tampered = json.dumps(manifest, separators=(",", ":")).encode("utf-8")
        archive = write_archive(self.dir / "SHORT-tampered.zip", "SHORT", entries, tampered)
        result = scan_archive.scan_archive(archive, self.rules, "SHORT")
        self.assertEqual("FAIL", result["verdict"])
        self.assertTrue(any("manifestSha256 mismatch" in e for e in result["manifest"]["errors"]),
                        result["manifest"]["errors"])

    def test_fractional_manifest_timestamp_scans_clean_and_markers_still_detected(self):
        entries = default_entries("SHORT")
        manifest_bytes = make_manifest_bytes(
            "SHORT", entries,
            extra_manifest_fields={"generatedAt": "2026-12-31T12:00:00.123456789Z"},
        )
        archive = write_archive(self.dir / "SHORT-fractional-timestamp.zip", "SHORT", entries, manifest_bytes)
        result = scan_archive.scan_archive(archive, self.rules, "SHORT")
        self.assertEqual("PASS", result["verdict"], result["failures"])
        self.assertEqual([], result["manifest"]["errors"])
        self.assertEqual(0, result["catch_all_hits"])

        entries[STATUS_PATH] = entries[STATUS_PATH] + b"leak EBMARK-target.example\n"
        manifest_bytes = make_manifest_bytes(
            "SHORT", entries,
            extra_manifest_fields={"generatedAt": "2026-12-31T12:00:00.123456789Z"},
        )
        archive = write_archive(self.dir / "SHORT-fractional-timestamp-leak.zip", "SHORT", entries, manifest_bytes)
        result = scan_archive.scan_archive(archive, self.rules, "SHORT")
        self.assertEqual("FAIL", result["verdict"])
        self.assertGreater(result["catch_all_hits"], 0)

    def test_entry_content_tamper_detected(self):
        entries = default_entries("SHORT")
        manifest_bytes = make_manifest_bytes("SHORT", entries)
        entries[STATUS_PATH] = b"changed after manifest\n"
        archive = write_archive(self.dir / "SHORT-entry-tamper.zip", "SHORT", entries, manifest_bytes)
        result = scan_archive.scan_archive(archive, self.rules, "SHORT")
        self.assertEqual("FAIL", result["verdict"])
        self.assertTrue(any("SHA-256 mismatch" in e for e in result["manifest"]["errors"]),
                        result["manifest"]["errors"])

    def test_withheld_entry_present_fails(self):
        entries = default_entries("SHORT")
        withheld = [{"sectionId": "status", "entryPath": STATUS_PATH, "reason": "unclassified"}]
        manifest_bytes = make_manifest_bytes(
            "SHORT", {README_PATH: entries[README_PATH]}, withheld=withheld,
            section_overrides={STATUS_PATH: {"bytes": 0, "status": "WITHHELD",
                                             "sha256": None, "withheldCount": 1}},
        )
        archive = write_archive(self.dir / "SHORT-withheld-leak.zip", "SHORT", entries, manifest_bytes)
        result = scan_archive.scan_archive(archive, self.rules, "SHORT")
        self.assertEqual("FAIL", result["verdict"])
        self.assertTrue(any("withheld entry present" in e for e in result["manifest"]["errors"]),
                        result["manifest"]["errors"])

    def test_zip_slip_guard_rejects_and_does_not_write_outside(self):
        archive = self.dir / "slip.zip"
        with zipfile.ZipFile(archive, "w") as zf:
            zf.writestr("../escape.txt", b"escape")
        outside = self.dir / "escape.txt"
        extract_dir = self.dir / "extract"
        extract_dir.mkdir()
        with self.assertRaises(scan_archive.ScanError) as ctx:
            scan_archive.safe_extract_zip(archive, extract_dir)
        self.assertIn("zip-slip", str(ctx.exception))
        self.assertFalse(outside.exists())

        result = scan_archive.scan_archive(archive, self.rules, "SHORT")
        self.assertEqual("FAIL", result["verdict"])
        self.assertTrue(any("zip-slip" in f for f in result["failures"]), result["failures"])

        absolute = self.dir / "absolute.zip"
        with zipfile.ZipFile(absolute, "w") as zf:
            zf.writestr("/tmp/scan-absolute-escape.txt", b"escape")
        result = scan_archive.scan_archive(absolute, self.rules, "SHORT")
        self.assertEqual("FAIL", result["verdict"])
        self.assertTrue(any("absolute entry path" in f for f in result["failures"]), result["failures"])

    def test_crc_mismatch_fails(self):
        entries = default_entries("SHORT")
        archive = write_archive(self.dir / "SHORT-stored.zip", "SHORT", entries,
                                compression=zipfile.ZIP_STORED)
        raw = bytearray(archive.read_bytes())
        needle = "summary: eblocker-status.log".encode("utf-8")
        idx = raw.find(needle)
        self.assertGreater(idx, 0)
        raw[idx] = ord("S")
        archive.write_bytes(bytes(raw))
        result = scan_archive.scan_archive(archive, self.rules, "SHORT")
        self.assertEqual("FAIL", result["verdict"])
        self.assertTrue(any("CRC" in f or "integrity" in f for f in result["failures"]),
                        result["failures"])

    def test_preview_marker_and_secret_hits_fail(self):
        entries = default_entries("SHORT")
        archive = write_archive(self.dir / "SHORT.zip", "SHORT", entries)
        with zipfile.ZipFile(archive) as zf:
            manifest_bytes = zf.read(MANIFEST_PATH)
        preview = write_preview(self.dir / "preview-SHORT.json", "SHORT", manifest_bytes,
                                extra_text=" EBMARK-User-Bob password=EBMARK-PW")
        result = scan_archive.scan_archive(archive, self.rules, "SHORT", preview)
        self.assertEqual("FAIL", result["verdict"])
        self.assertEqual("FAIL", result["preview"]["verdict"])
        self.assertGreater(sum(result["preview"]["marker_hits"].values()), 0)
        self.assertGreater(result["preview"]["secret_hit_total"], 0)

    def test_missing_preview_in_export_dir_fails(self):
        export_dir = self.dir / "export"
        export_dir.mkdir()
        entries = default_entries("SHORT")
        manifest_bytes = make_manifest_bytes("SHORT", entries)
        write_archive(export_dir / "SHORT.zip", "SHORT", entries, manifest_bytes)
        _ = write_preview(export_dir / "preview-SHORT.json", "SHORT", manifest_bytes)
        result = scan_archive.run_export_dir(self.rules, export_dir)
        self.assertEqual("FAIL", result["overall_verdict"])
        self.assertTrue(any("missing archive" in f for f in result["profiles"]["SUPPORT"]["failures"]))
        self.assertTrue(any("missing preview" in f for f in result["profiles"]["SUPPORT"]["failures"]))

    def test_uppercase_ipv6_and_previously_omitted_literals_fail_short(self):
        cases = [
            ("ipv6", "2001:DB8:0102:0304:0000:0000:0000:005A"),
            ("ipv6", "2001:0DB8:0102:0304:0000:0000:0000:005A"),
            ("ipv6", "fe80::1"),
            ("ipv6", "2001:db8:102:304::/64"),
            ("ipv4", "203.0.113.0"),
            ("ipv4", "10.77.88.255"),
        ]
        for index, (marker_class, value) in enumerate(cases):
            entries = default_entries("SHORT")
            entries[STATUS_PATH] = f"leak {value} here\n".encode("utf-8")
            archive = write_archive(self.dir / f"SHORT-literal-{index}.zip", "SHORT", entries)
            result = scan_archive.scan_archive(archive, self.rules, "SHORT")
            self.assertEqual("FAIL", result["verdict"], value)
            self.assertGreater(result["marker_hits"][marker_class], 0, value)
            code = scan_archive.main(["--rules", str(RULES_PATH), "--profile", "SHORT",
                                      str(archive), "--quiet"])
            self.assertEqual(1, code, value)

    def test_detail_metadata_entries_are_marker_scanned(self):
        entries = default_entries("DETAIL")
        entries[STATUS_PATH] = b"raw collected 203.0.113.17 EBMARK-Device-Laptop-Alice\n"
        # Raw collected content stays informational in DETAIL.
        archive = write_archive(self.dir / "DETAIL-raw.zip", "DETAIL", entries)
        result = scan_archive.scan_archive(archive, self.rules, "DETAIL")
        self.assertEqual("PASS", result["verdict"], result["failures"])
        self.assertGreater(result["raw_markers_present"]["names"], 0)
        self.assertGreater(result["raw_catch_all_hits"], 0)
        self.assertEqual(0, result["catch_all_hits"])

        # README marker leak must fail even in DETAIL.
        readme_entries = default_entries("DETAIL")
        readme_entries[README_PATH] = b"leaked EBMARK-Device-Laptop-Alice\n"
        archive = write_archive(self.dir / "DETAIL-readme-leak.zip", "DETAIL", readme_entries)
        result = scan_archive.scan_archive(archive, self.rules, "DETAIL")
        self.assertEqual("FAIL", result["verdict"])
        self.assertGreater(result["marker_hits"]["names"], 0)
        self.assertGreater(result["catch_all_hits"], 0)

        # manifest.json marker leak must fail even in DETAIL (hash remains valid).
        manifest_entries = default_entries("DETAIL")
        manifest_bytes = make_manifest_bytes(
            "DETAIL", manifest_entries,
            extra_manifest_fields={"debugNote": "EBMARK-Device-Laptop-Alice"},
        )
        archive = write_archive(self.dir / "DETAIL-manifest-leak.zip", "DETAIL",
                                manifest_entries, manifest_bytes)
        result = scan_archive.scan_archive(archive, self.rules, "DETAIL")
        self.assertEqual("FAIL", result["verdict"])
        self.assertTrue(any("marker hits" in f or "catch-all" in f for f in result["failures"]),
                        result["failures"])

        # Entry name marker must fail even in DETAIL.
        name_entries = default_entries("DETAIL")
        name_entries[PREFIX + "EBMARK-Device-Laptop-Alice.log"] = b"content\n"
        extra_sections = [("logs.openvpn", "OpenVPN log", PREFIX + "EBMARK-Device-Laptop-Alice.log", "INCLUDED")]
        manifest_bytes = make_manifest_bytes("DETAIL", name_entries, extra_sections=extra_sections)
        archive = write_archive(self.dir / "DETAIL-name-leak.zip", "DETAIL", name_entries, manifest_bytes)
        result = scan_archive.scan_archive(archive, self.rules, "DETAIL")
        self.assertEqual("FAIL", result["verdict"])
        self.assertGreater(result["catch_all_hits"], 0)

    def test_key_file_name_entry_fails(self):
        entries = default_entries("SHORT")
        entries[PREFIX + "private.key"] = b"dummy content\n"
        extra_sections = [("logs.openvpn", "OpenVPN log", PREFIX + "private.key", "INCLUDED")]
        manifest_bytes = make_manifest_bytes("SHORT", entries, extra_sections=extra_sections)
        archive = write_archive(self.dir / "SHORT-key-file.zip", "SHORT", entries, manifest_bytes)
        result = scan_archive.scan_archive(archive, self.rules, "SHORT")
        self.assertEqual("FAIL", result["verdict"])
        self.assertEqual([PREFIX + "private.key"], result["key_file_hits"])
        self.assertEqual(0, sum(result["marker_hits"].values()))
        self.assertEqual(0, result["catch_all_hits"])
        self.assertEqual(0, result["secret_hit_total"])
        self.assertTrue(any("key-material" in f for f in result["failures"]), result["failures"])
        code = scan_archive.main(["--rules", str(RULES_PATH), "--profile", "SHORT",
                                  str(archive), "--quiet"])
        self.assertEqual(1, code)

    def test_rules_contain_no_real_secret_values(self):
        raw = RULES_PATH.read_text(encoding="utf-8")
        self.assertNotIn("-----BEGIN RSA PRIVATE KEY-----", raw)
        self.assertNotIn("ghp_", raw)
        # Rules must use synthetic EBMARK markers only for credential values.
        self.assertIn("EBMARK", raw)
        parsed = json.loads(raw)
        for values in (parsed.get("allowlistedRemnants") or {}).values():
            for value in values:
                self.assertNotIn("EBMARK", value)
        for marker_class in parsed["markerClasses"].values():
            for entry in marker_class["patterns"]:
                regex = entry["regex"] if isinstance(entry, dict) else entry
                self.assertNotRegex(regex, r"-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----")


if __name__ == "__main__":
    unittest.main()
