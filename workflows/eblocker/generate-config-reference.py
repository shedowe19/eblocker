#!/usr/bin/env python3
"""Generate docs/configuration-reference.md from the eBlocker configuration.properties.

The parser reads Java-style properties lines of the form ``key = value`` and
attaches contiguous ``#``/``!`` comment lines directly above a key as its
description. Values for password/secret keys are redacted by default.

Usage:
    python3 tools/generate-config-reference.py
    python3 tools/generate-config-reference.py --check
    python3 tools/generate-config-reference.py --source path --output path
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_SOURCE = ROOT / "eblocker-icapserver/src/main/resources/configuration.properties"
DEFAULT_OUTPUT = ROOT / "docs/configuration-reference.md"
# Redact credential-like values, but keep numeric settings such as
# authentication.passwordReset.validity.seconds or passwordFailed.maxPenalty.seconds.
SECRET_KEY_RE = re.compile(r"[._-](password|passwd|secret|token)$", re.IGNORECASE)


def escape_cell(value: str) -> str:
    return value.replace("\\", "\\\\").replace("|", "\\|").replace("\n", " ")


def parse_properties(path: Path):
    entries = []
    comments: list[str] = []
    with path.open(encoding="utf-8") as handle:
        for lineno, raw in enumerate(handle, start=1):
            line = raw.strip()
            if not line:
                comments = []
                continue
            if line.startswith("#") or line.startswith("!"):
                text = line.lstrip("#!").strip()
                if text:
                    comments.append(text)
                continue
            if "=" in line:
                key, value = line.split("=", 1)
                entries.append(
                    {
                        "key": key.strip(),
                        "value": value.strip(),
                        "comment": " ".join(comments),
                        "line": lineno,
                    }
                )
            comments = []
    return entries


def render(entries, source: Path) -> str:
    try:
        source_name = source.resolve().relative_to(ROOT).as_posix()
    except ValueError:
        source_name = source.as_posix()

    lines = [
        "# Configuration Reference",
        "",
        "This file is generated from",
        f"[`{source_name}`](../{source_name}) by",
        "[`tools/generate-config-reference.py`](../tools/generate-config-reference.py).",
        "Do not edit it by hand; change the source properties or the generator",
        "and run `python3 tools/generate-config-reference.py`.",
        "",
        f"**Keys:** {len(entries)}",
        "",
        "Values for credential keys whose names end in `password`, `passwd`,",
        "`secret`, or `token` are shown as `<redacted>`; the real values remain",
        "in the source file.",
        "An empty description means the source has no comment directly above the",
        "key. Key names, defaults, and line references reflect the source at",
        "generation time.",
        "",
        "| Key | Default value | Description |",
        "| --- | --- | --- |",
    ]
    for entry in entries:
        value = entry["value"]
        if SECRET_KEY_RE.search(entry["key"]):
            value = "<redacted>"
        lines.append(
            "| `{}` | `{}` | {} |".format(
                escape_cell(entry["key"]),
                escape_cell(value),
                escape_cell(entry["comment"]),
            )
        )
    lines.extend(
        [
            "",
            "---",
            "",
            "Generated from line-by-line parsing of the properties file; comments",
            "are attached only when they immediately precede a key with no blank line",
            "in between. Redaction is a documentation safeguard, not a change to the",
            "runtime configuration.",
            "",
        ]
    )
    return "\n".join(lines)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=DEFAULT_SOURCE)
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument(
        "--check",
        action="store_true",
        help="exit non-zero if the output file is missing or stale",
    )
    args = parser.parse_args()

    entries = parse_properties(args.source)
    content = render(entries, args.source)

    if args.check:
        if not args.output.exists():
            print(f"Missing generated file: {args.output}", file=sys.stderr)
            return 1
        current = args.output.read_text(encoding="utf-8")
        if current != content:
            print(
                f"{args.output} is out of date; run tools/generate-config-reference.py",
                file=sys.stderr,
            )
            return 1
        print(f"{args.output} is up to date ({len(entries)} keys)")
        return 0

    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(content, encoding="utf-8")
    print(f"Wrote {args.output} with {len(entries)} keys")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
