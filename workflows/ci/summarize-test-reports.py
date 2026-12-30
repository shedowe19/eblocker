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
"""Write a compact Markdown summary of Maven Surefire/Failsafe XML reports.

The summary is written to stdout and appended to $GITHUB_STEP_SUMMARY when
that variable is set. Optionally, when EBLOCKER_CI_REPORT_DIR is set and
writable, the XML reports and summary.md are copied into that local directory
(useful for self-hosted runners / evidence collection). The GitHub-hosted
default is a no-op because EBLOCKER_CI_REPORT_DIR is unset.

Malformed, empty or missing XML reports are tolerated so that the summary step
can always run (if: always()) without masking earlier test failures.

Usage:
    python3 workflows/ci/summarize-test-reports.py
    python3 workflows/ci/summarize-test-reports.py --root . --log-dir /tmp/ci-reports
"""

from __future__ import annotations

import argparse
import html
import os
import shutil
import sys
import xml.etree.ElementTree as ET
from dataclasses import dataclass, field
from pathlib import Path

MAX_DETAILED_FAILURES = 25
MAX_MESSAGE_LENGTH = 240
XML_GLOBS = (
    "**/target/surefire-reports/*.xml",
    "**/target/failsafe-reports/*.xml",
)
LOG_LABELS = {
    "c-network-tools": "C DHCP option parser",
    "go-eblocker-tls-forwarder": "Go eblocker-tls-forwarder",
    "go-eblocker-quic-proxy": "Go eblocker-quic-proxy",
    "go-eblocker-license-server": "Go eblocker-license-server",
    "go-eblocker-coredns": "Go eblocker-coredns",
    "mvn-verify": "Maven verify",
}


@dataclass
class ModuleStats:
    tests: int = 0
    failures: int = 0
    errors: int = 0
    skipped: int = 0

    def add(self, other: "ModuleStats") -> None:
        self.tests += other.tests
        self.failures += other.failures
        self.errors += other.errors
        self.skipped += other.skipped


@dataclass
class FailureDetail:
    module: str
    classname: str
    method: str
    kind: str
    message: str


@dataclass
class LogResult:
    label: str
    stem: str
    status: str


@dataclass
class ReportCollection:
    modules: dict[str, ModuleStats] = field(default_factory=dict)
    details: list[FailureDetail] = field(default_factory=list)
    warnings: list[tuple[str, str]] = field(default_factory=list)


def clean_text(value: object) -> str:
    """Collapse whitespace/control characters to keep Markdown single-line."""
    return " ".join(str(value).split())


def escape_markdown(value: object) -> str:
    """Escape text for safe use in Markdown/HTML step summaries."""
    return html.escape(clean_text(value), quote=False).replace("|", "&#124;")


def markdown_code(value: object) -> str:
    """Render an HTML-escaped inline code span (also safe inside tables)."""
    return f"<code>{escape_markdown(value)}</code>"


def parse_non_negative_int(value: str | None) -> int:
    try:
        parsed = int(value or 0)
    except (TypeError, ValueError):
        return 0
    return max(parsed, 0)


def discover_xml_files(root: Path) -> list[Path]:
    if not root.is_dir():
        return []
    found: dict[str, Path] = {}
    for pattern in XML_GLOBS:
        for path in root.glob(pattern):
            if path.is_file():
                try:
                    relative = path.relative_to(root).as_posix()
                except ValueError:
                    relative = path.as_posix()
                found.setdefault(relative, path)
    return [found[key] for key in sorted(found)]


def module_for_path(root: Path, path: Path) -> str:
    module_dir = path.parent.parent.parent
    try:
        relative = module_dir.relative_to(root)
    except ValueError:
        return module_dir.as_posix() or "."
    return relative.as_posix() if relative.parts else "."


def extract_message(element: ET.Element) -> str:
    raw = element.get("message") or element.get("type") or ""
    if not raw:
        raw = element.text or ""
    message = clean_text(raw)
    if len(message) > MAX_MESSAGE_LENGTH:
        message = message[: MAX_MESSAGE_LENGTH - 3].rstrip() + "..."
    return message


def parse_report(path: Path, module: str) -> tuple[ModuleStats, list[FailureDetail], str | None]:
    try:
        xml_root = ET.parse(path).getroot()
    except (ET.ParseError, OSError, ValueError) as exc:
        return ModuleStats(), [], str(exc)

    testcases = list(xml_root.iter("testcase"))
    stats = ModuleStats()
    details: list[FailureDetail] = []

    if testcases:
        parent_map = {
            child: parent
            for parent in xml_root.iter()
            for child in parent
        }
        for testcase in testcases:
            stats.tests += 1
            children = {child.tag: child for child in list(testcase)}
            failure = children.get("failure")
            error = children.get("error")
            skipped = children.get("skipped")

            suite = parent_map.get(testcase)
            while suite is not None and suite.tag != "testsuite":
                suite = parent_map.get(suite)
            suite_name = suite.get("name") if suite is not None else ""
            classname = testcase.get("classname") or suite_name or "unknown"
            method = testcase.get("name") or "unknown"

            if failure is not None:
                stats.failures += 1
                details.append(FailureDetail(
                    module=module,
                    classname=classname,
                    method=method,
                    kind="failure",
                    message=extract_message(failure),
                ))
            if error is not None:
                stats.errors += 1
                details.append(FailureDetail(
                    module=module,
                    classname=classname,
                    method=method,
                    kind="error",
                    message=extract_message(error),
                ))
            if skipped is not None:
                stats.skipped += 1
    else:
        suites = list(xml_root.iter("testsuite"))
        if not suites and xml_root.tag in ("testsuite", "testsuites"):
            suites = [xml_root]
        for suite in suites:
            stats.tests += parse_non_negative_int(suite.get("tests"))
            stats.failures += parse_non_negative_int(suite.get("failures"))
            stats.errors += parse_non_negative_int(suite.get("errors"))
            stats.skipped += parse_non_negative_int(suite.get("skipped"))

    return stats, details, None


def collect_reports(root: Path) -> tuple[ReportCollection, list[Path]]:
    collection = ReportCollection()
    xml_files = discover_xml_files(root)
    for path in xml_files:
        module = module_for_path(root, path)
        stats, details, warning = parse_report(path, module)
        if warning is not None:
            try:
                relative = path.relative_to(root).as_posix()
            except ValueError:
                relative = path.as_posix()
            collection.warnings.append((relative, warning))
            continue
        collection.modules.setdefault(module, ModuleStats()).add(stats)
        collection.details.extend(details)

    collection.details.sort(key=lambda item: (
        item.module, item.classname, item.method, item.kind, item.message))
    return collection, xml_files


def collect_log_results(log_dir: Path | None) -> list[LogResult]:
    if log_dir is None or not log_dir.is_dir():
        return []
    results: list[LogResult] = []
    for log_path in sorted(log_dir.glob("*.log")):
        if not log_path.is_file():
            continue
        stem = log_path.stem
        exit_path = log_path.with_suffix(".exit")
        status = "**UNKNOWN** (exit status file missing)"
        if exit_path.is_file():
            try:
                exit_code = int(exit_path.read_text(encoding="utf-8").strip())
            except (OSError, ValueError):
                status = "**UNKNOWN** (invalid exit status file)"
            else:
                status = "**PASS**" if exit_code == 0 else f"**FAIL** (exit code {exit_code})"
        results.append(LogResult(
            label=LOG_LABELS.get(stem, stem),
            stem=stem,
            status=status,
        ))
    return results


def render_summary(collection: ReportCollection, logs: list[LogResult],
                   copy_warning: str | None = None) -> str:
    lines: list[str] = ["## Maven test report", ""]

    if not collection.modules:
        lines.append(
            "No Surefire/Failsafe XML reports found under "
            "`**/target/surefire-reports/*.xml` or "
            "`**/target/failsafe-reports/*.xml`."
        )
        lines.append("")

    lines.extend([
        "| Module | Tests | Failures | Errors | Skipped |",
        "| --- | ---: | ---: | ---: | ---: |",
    ])
    totals = ModuleStats()
    for module in sorted(collection.modules):
        stats = collection.modules[module]
        totals.add(stats)
        label = module if module != "." else "(root)"
        lines.append(
            f"| {markdown_code(label)} | {stats.tests} | {stats.failures} | "
            f"{stats.errors} | {stats.skipped} |"
        )
    lines.append(
        f"| **Total** | **{totals.tests}** | **{totals.failures}** | "
        f"**{totals.errors}** | **{totals.skipped}** |"
    )
    lines.append("")

    if collection.warnings:
        lines.append(
            f"> Note: {len(collection.warnings)} XML report(s) could not be "
            "parsed and were skipped."
        )
        lines.append("")

    lines.extend(["### Failed or errored tests", ""])
    if collection.details:
        total_details = len(collection.details)
        shown = min(total_details, MAX_DETAILED_FAILURES)
        lines.append(
            f"{total_details} failed/errored tests; showing {shown} of {total_details}:"
        )
        lines.append("")
        for detail in collection.details[:MAX_DETAILED_FAILURES]:
            identifier = f"{detail.classname}#{detail.method}"
            message = escape_markdown(detail.message) if detail.message else "(no message)"
            lines.append(
                f"- {markdown_code(identifier)} (module "
                f"{markdown_code(detail.module)}, {detail.kind}): {message}"
            )
        if total_details > MAX_DETAILED_FAILURES:
            lines.append("")
            lines.append(
                f"... and {total_details - MAX_DETAILED_FAILURES} more "
                "failed/errored tests omitted; see the job log."
            )
    else:
        lines.append("No failed or errored tests.")
    lines.append("")
    lines.append(
        "Full details and stack traces are in the job log "
        "(Maven Surefire/Failsafe output)."
    )
    lines.append("")

    has_ui_xml = any(
        module == "eblocker-ui" or module.startswith("eblocker-ui/")
        for module in collection.modules
    )
    if not has_ui_xml:
        lines.append(
            "UI tests (Vitest in `eblocker-ui`) do not produce Surefire/Failsafe "
            "XML; see the Maven step in the job log (`mvn -B -ntp verify`)."
        )
        lines.append("")

    if logs:
        lines.append("### Non-XML test logs")
        lines.append("")
        for log in logs:
            lines.append(
                f"- {escape_markdown(log.label)} ({markdown_code(log.stem)}): "
                f"{log.status}"
            )
        lines.append("")
        lines.append(
            "Full output of these test steps was streamed to the job log."
        )
        lines.append("")

    if collection.warnings:
        lines.append("### Report parser warnings")
        lines.append("")
        for relative, warning in collection.warnings:
            lines.append(
                f"- {markdown_code(relative)}: {escape_markdown(warning)}"
            )
        lines.append("")

    if copy_warning:
        lines.append("### Local report copy")
        lines.append("")
        lines.append(
            f"Local report copy skipped: {escape_markdown(copy_warning)}"
        )
        lines.append("")

    return "\n".join(lines).rstrip() + "\n"


def copy_report_dir(report_dir: Path, root: Path, xml_files: list[Path],
                    summary: str) -> str | None:
    try:
        report_dir.mkdir(parents=True, exist_ok=True)
        if not report_dir.is_dir():
            raise NotADirectoryError(str(report_dir))
        for xml_file in xml_files:
            try:
                relative = xml_file.relative_to(root)
            except ValueError:
                relative = Path(xml_file.name)
            destination = report_dir / relative
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(xml_file, destination)
        (report_dir / "summary.md").write_text(summary, encoding="utf-8")
    except OSError as exc:
        return str(exc)
    return None


def write_step_summary(markdown: str) -> None:
    summary_path = os.environ.get("GITHUB_STEP_SUMMARY", "").strip()
    if not summary_path:
        return
    try:
        with open(summary_path, "a", encoding="utf-8") as handle:
            handle.write(markdown)
    except OSError as exc:
        print(
            f"warning: could not append to GITHUB_STEP_SUMMARY "
            f"{summary_path}: {exc}",
            file=sys.stderr,
        )


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--root",
        type=Path,
        default=Path.cwd(),
        help="repository root containing **/target/{surefire,failsafe}-reports/*.xml",
    )
    parser.add_argument(
        "--log-dir",
        type=Path,
        default=Path(os.environ.get("EBLOCKER_CI_LOG_DIR", "/tmp/ci-reports")),
        help="directory with *.log and *.exit files from non-Maven test steps",
    )
    parser.add_argument(
        "--report-dir",
        type=Path,
        default=None,
        help="optional local directory for XML reports and summary.md "
             "(default: EBLOCKER_CI_REPORT_DIR, unset = no copy)",
    )
    args = parser.parse_args()

    root = args.root.resolve()
    report_dir: Path | None = args.report_dir
    if report_dir is None:
        env_report_dir = os.environ.get("EBLOCKER_CI_REPORT_DIR", "").strip()
        if env_report_dir:
            report_dir = Path(env_report_dir)

    collection, xml_files = collect_reports(root)
    logs = collect_log_results(args.log_dir)
    markdown = render_summary(collection, logs)

    if report_dir is not None:
        copy_error = copy_report_dir(report_dir, root, xml_files, markdown)
        if copy_error is not None:
            print(
                f"warning: local report directory {report_dir}: {copy_error}; "
                "continuing without local copy",
                file=sys.stderr,
            )
            markdown = render_summary(collection, logs, copy_warning=copy_error)

    sys.stdout.write(markdown)
    write_step_summary(markdown)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
