"""Report unique instrumented Scala lines alongside scoverage's statement and branch rates."""

import argparse
from collections import defaultdict
from pathlib import Path
from xml.etree import ElementTree


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("report", type=Path)
    parser.add_argument("--minimum", type=float, default=0)
    args = parser.parse_args()

    lines = defaultdict(set)
    covered = defaultdict(set)
    for _, statement in ElementTree.iterparse(args.report):
        if statement.tag != "statement":
            continue
        source = statement.attrib["source"]
        line = (source, int(statement.attrib["line"]))
        relative = source.partition("/ru/tpu/project/")[2]
        group = "/".join(relative.split("/")[:2]) if relative else "other"
        lines[group].add(line)
        if int(statement.attrib["invocation-count"]) > 0:
            covered[group].add(line)
        statement.clear()

    if not lines:
        parser.error("No instrumented statements in report")

    def show(name, hits, total):
        rate = 100 * hits / total
        print(f"{name:20} {hits:5}/{total:<5} {rate:6.2f}%")
        return rate

    print("Scala line coverage (at least one statement executed on the line)")
    for group in sorted(lines):
        show(group, len(covered[group]), len(lines[group]))
    rate = show("Total", sum(map(len, covered.values())), sum(map(len, lines.values())))
    if rate < args.minimum:
        raise SystemExit(f"Line coverage below {args.minimum:g}%")


if __name__ == "__main__":
    main()
