#!/usr/bin/env python3
"""Prints a Markdown summary of a Kover (JaCoCo format) XML report.

With --warn-below, also emits a GitHub Actions warning on stderr if the line
coverage is lower. That is a soft threshold: the exit code stays 0.
"""

import argparse
import sys
import xml.etree.ElementTree as ET


def counters(element):
    """Counter type -> (covered, total) of the element itself, not its children."""
    result = {}
    for counter in element.findall("counter"):
        covered, missed = int(counter.get("covered")), int(counter.get("missed"))
        result[counter.get("type")] = (covered, covered + missed)
    return result


def percent(counter):
    covered, total = counter
    return 100 * covered / total if total else 100.0


def cell(counter):
    return f"{percent(counter):.1f} % ({counter[0]}/{counter[1]})"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("report")
    parser.add_argument("--warn-below", type=float, metavar="PERCENT")
    args = parser.parse_args()

    root = ET.parse(args.report).getroot()
    total = counters(root)
    none = (0, 0)

    print("## Code coverage")
    print()
    print("| Package | Lines | Branches |")
    print("| --- | ---: | ---: |")
    print(f"| **Total** | **{cell(total.get('LINE', none))}** | **{cell(total.get('BRANCH', none))}** |")
    for package in sorted(root.findall("package"), key=lambda p: p.get("name")):
        found = counters(package)
        name = package.get("name").replace("/", ".")
        print(f"| `{name}` | {cell(found.get('LINE', none))} | {cell(found.get('BRANCH', none))} |")

    lines = percent(total.get("LINE", none))
    if args.warn_below is not None and lines < args.warn_below:
        print(f"::warning::Line coverage is {lines:.1f} %, below {args.warn_below:g} %", file=sys.stderr)


if __name__ == "__main__":
    main()
