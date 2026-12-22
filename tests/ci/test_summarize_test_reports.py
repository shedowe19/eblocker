#!/usr/bin/env python3
# Copyright 2026 eBlocker Open Source GmbH
#
# Licensed under the EUPL, Version 1.2 or - as soon they will be approved by
# the European Commission - subsequent versions of the EUPL (the "License").
# You may not use this work except in compliance with the License. You may
# obtain a copy of the License at https://joinup.ec.europa.eu/page/eupl-text-11-12
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
# WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
# License for the specific language governing permissions and limitations
# under the License.
#
# SPDX-License-Identifier: EUPL-1.2
"""Unit tests for workflows/ci/summarize-test-reports.py."""

from __future__ import annotations

import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
SCRIPT = REPO_ROOT / "workflows/ci/summarize-test-reports.py"
FIXTURE_REPORTS = REPO_ROOT / "tests/ci/fixtures/reports"


class SummarizeTestReportsTests(unittest.TestCase):
    def setUp(self) -> None:
        self.workspace = tempfile.TemporaryDirectory(prefix="ci-reports-test-")
        self.addCleanup(self.workspace.cleanup)
        self.tmp = Path(self.workspace.name)
        self.empty_logs = self.tmp / "no-logs"

    def run_summarizer(self, root: Path, *, log_dir: Path | None = None,
                       report_dir: Path | None = None,
                       step_summary: Path | None = None,
                       env_extra: dict[str, str] | None = None):
        env = os.environ.copy()
        for key in ("EBLOCKER_CI_REPORT_DIR", "EBLOCKER_CI_LOG_DIR",
                    "GITHUB_STEP_SUMMARY"):
            env.pop(key, None)
        if env_extra:
            env.update(env_extra)
        args = [sys.executable, str(SCRIPT), "--root", str(root)]
        args += ["--log-dir", str(log_dir if log_dir is not None else self.empty_logs)]
        if report_dir is not None:
            args += ["--report-dir", str(report_dir)]
        if step_summary is not None:
            args += ["--summary-out", str(step_summary)]
        return subprocess.run(
            args,
            cwd=REPO_ROOT,
            env=env,
            text=True,
            capture_output=True,
            check=False,
        )

    def assert_ok(self, result: subprocess.CompletedProcess[str]) -> None:
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stderr, "")

    def test_success_failure_error_skipped_and_multiple_modules(self) -> None:
        result = self.run_summarizer(FIXTURE_REPORTS)
        self.assert_ok(result)
        output = result.stdout

        self.assertIn("| Module | Tests | Failures | Errors | Skipped |", output)
        self.assertIn("| <code>module-a</code> | 6 | 1 | 1 | 1 |", output)
        self.assertIn("| <code>module-b</code> | 3 | 1 | 0 | 1 |", output)
        self.assertIn("| **Total** | **9** | **2** | **1** | **2** |", output)

        self.assertIn("<code>com.example.MixedTest#failsWithSpecialChars</code>", output)
        self.assertIn("<code>com.example.MixedTest#throwsError</code>", output)
        self.assertIn("<code>com.example.IntegrationIT#failsafeFailure</code>", output)
        self.assertIn(
            "expected &lt;tag&gt; &amp; value, got &#124; pipe", output)
        self.assertIn('boom &amp; "quoted"', output)
        self.assertIn("integration failed because response was 500", output)

        self.assertIn("2 XML report(s) could not be parsed", output)
        self.assertIn("TEST-com.example.BrokenTest.xml", output)
        self.assertIn("TEST-com.example.EmptyTest.xml", output)
        self.assertIn(
            "Full details and stack traces are in the job log", output)
        self.assertIn("Vitest", output)
        self.assertIn("do not produce Surefire/Failsafe XML", output)
        self.assertNotIn("Non-XML test logs", output)

    def test_missing_reports_directory_is_tolerated(self) -> None:
        empty_root = self.tmp / "empty-project"
        empty_root.mkdir()
        result = self.run_summarizer(empty_root)
        self.assert_ok(result)
        output = result.stdout
        self.assertIn("No Surefire/Failsafe XML reports found", output)
        self.assertIn("| **Total** | **0** | **0** | **0** | **0** |", output)
        self.assertIn("Vitest", output)

    def test_missing_root_directory_is_tolerated(self) -> None:
        result = self.run_summarizer(self.tmp / "does-not-exist")
        self.assert_ok(result)
        self.assertIn("No Surefire/Failsafe XML reports found", result.stdout)

    def test_suite_without_testcases_uses_testsuite_attributes(self) -> None:
        root = self.tmp / "attrs-project"
        reports = root / "module-attrs/target/surefire-reports"
        reports.mkdir(parents=True)
        (reports / "TEST-com.example.AttrTest.xml").write_text(
            '<?xml version="1.0"?>\n'
            '<testsuite name="com.example.AttrTest" tests="4" failures="1" '
            'errors="2" skipped="1"/>\n',
            encoding="utf-8",
        )
        result = self.run_summarizer(root)
        self.assert_ok(result)
        self.assertIn("| <code>module-attrs</code> | 4 | 1 | 2 | 1 |", result.stdout)

    def test_non_maven_test_logs_include_pass_fail_and_unknown(self) -> None:
        log_dir = self.tmp / "logs"
        log_dir.mkdir()
        (log_dir / "c-network-tools.log").write_text("C tests passed\n", encoding="utf-8")
        (log_dir / "c-network-tools.exit").write_text("0\n", encoding="utf-8")
        (log_dir / "go-eblocker-tls-forwarder.log").write_text("Go tests failed\n", encoding="utf-8")
        (log_dir / "go-eblocker-tls-forwarder.exit").write_text("1\n", encoding="utf-8")
        (log_dir / "go-eblocker-quic-proxy.log").write_text("Go tests passed\n", encoding="utf-8")
        (log_dir / "go-eblocker-quic-proxy.exit").write_text("0\n", encoding="utf-8")
        (log_dir / "go-eblocker-coredns.log").write_text("Go log without exit file\n", encoding="utf-8")
        result = self.run_summarizer(FIXTURE_REPORTS, log_dir=log_dir)
        self.assert_ok(result)
        output = result.stdout
        self.assertIn("Non-XML test logs", output)
        self.assertIn("C DHCP option parser", output)
        self.assertIn("**PASS**", output)
        self.assertIn("Go eblocker-tls-forwarder", output)
        self.assertIn("Go eblocker-quic-proxy", output)
        self.assertIn("**FAIL** (exit code 1)", output)
        self.assertIn("Go eblocker-coredns", output)
        self.assertIn("**UNKNOWN**", output)
        self.assertNotIn("C tests passed", output)
        self.assertNotIn("Go tests failed", output)

    def test_failure_limit_and_message_truncation(self) -> None:
        root = self.tmp / "many-project"
        reports = root / "module-many/target/surefire-reports"
        reports.mkdir(parents=True)
        cases = []
        for index in range(30):
            message = f"case {index}: " + ("x" * 400)
            cases.append(
                f'  <testcase name="case{index}" classname="com.example.ManyTest">'
                f'<failure message="{message}">stack</failure></testcase>'
            )
        (reports / "TEST-com.example.ManyTest.xml").write_text(
            '<?xml version="1.0"?>\n'
            '<testsuite name="com.example.ManyTest" tests="30" failures="30">\n'
            + "\n".join(cases)
            + "\n</testsuite>\n",
            encoding="utf-8",
        )
        result = self.run_summarizer(root)
        self.assert_ok(result)
        output = result.stdout
        bullets = [
            line for line in output.splitlines()
            if line.startswith("- <code>com.example.ManyTest#case")
        ]
        self.assertEqual(len(bullets), 25)
        self.assertIn("30 failed/errored tests", output)
        self.assertIn("showing 25", output)
        self.assertIn("5 more failed/errored tests omitted", output)
        self.assertTrue(all(len(line) < 400 for line in bullets))
        self.assertNotIn("x" * 300, output)

    def test_report_dir_env_copies_xml_and_summary(self) -> None:
        report_dir = self.tmp / "local-reports"
        step_summary = self.tmp / "github-step-summary.md"
        result = self.run_summarizer(
            FIXTURE_REPORTS,
            env_extra={
                "EBLOCKER_CI_REPORT_DIR": str(report_dir),
                "GITHUB_STEP_SUMMARY": str(step_summary),
            },
        )
        self.assert_ok(result)
        summary_file = report_dir / "summary.md"
        self.assertTrue(summary_file.is_file())
        self.assertEqual(summary_file.read_text(encoding="utf-8"), result.stdout)
        self.assertEqual(step_summary.read_text(encoding="utf-8"), result.stdout)

        xml_files = sorted(FIXTURE_REPORTS.rglob("*.xml"))
        self.assertEqual(len(xml_files), 5)
        for source in xml_files:
            relative = source.relative_to(FIXTURE_REPORTS)
            copied = report_dir / relative
            self.assertTrue(copied.is_file(), f"missing copied XML: {relative}")
            self.assertEqual(copied.read_bytes(), source.read_bytes())

    def test_unwritable_report_dir_does_not_fail_summary(self) -> None:
        blocking_file = self.tmp / "not-a-directory"
        blocking_file.write_text("blocker\n", encoding="utf-8")
        result = self.run_summarizer(
            FIXTURE_REPORTS,
            env_extra={"EBLOCKER_CI_REPORT_DIR": str(blocking_file)},
        )
        self.assertEqual(result.returncode, 0)
        self.assertIn("warning: local report directory", result.stderr)
        self.assertIn("Local report copy skipped", result.stdout)
        self.assertIn("| **Total** | **9** | **2** | **1** | **2** |", result.stdout)


if __name__ == "__main__":
    unittest.main()
