#!/usr/bin/env python3
"""Gate Android lint on the bridge integration, not on the project-wide backlog."""
import argparse
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

SCOPED_PREFIXES = ("app/src/main/java/me/rerere/rikkahub/data/ai/bridge/",)


def totals(report: Path) -> dict[str, int]:
    counts: dict[str, int] = {}
    for issue in ET.parse(report).getroot().findall("issue"):
        severity = issue.get("severity") or "Unknown"
        counts[severity] = counts.get(severity, 0) + 1
    return counts


def scoped_issues(report: Path, prefixes=SCOPED_PREFIXES) -> list[tuple[str, str, str, str]]:
    found: list[tuple[str, str, str, str]] = []
    for issue in ET.parse(report).getroot().findall("issue"):
        for location in issue.findall("location"):
            file = (location.get("file") or "").replace("\\", "/")
            if any(prefix in file for prefix in prefixes):
                found.append(
                    (issue.get("severity") or "Unknown", issue.get("id") or "Unknown", file, location.get("line") or "?")
                )
                break
    return found


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("report", type=Path, help="app/build/reports/lint-results-githubDebug.xml")
    args = parser.parse_args()
    # The backlog predates this integration; print it so the gate never hides it.
    print(f"Project lint totals (pre-existing, not gated): {totals(args.report)}")
    issues = scoped_issues(args.report)
    if issues:
        for severity, name, file, line in issues:
            print(f"{severity}: {name} at {file}:{line}", file=sys.stderr)
        raise SystemExit(f"{len(issues)} lint diagnostic(s) in the bridge integration")
    print("PASS: no lint diagnostics in app/src/main/java/me/rerere/rikkahub/data/ai/bridge")


if __name__ == "__main__":
    main()
