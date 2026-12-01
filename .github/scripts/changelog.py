#!/usr/bin/env python3
"""Groups conventional-commit subjects in a git range into release notes.

usage: changelog.py <rev-range> [--flat]

  --flat   one bullet per commit, no headings (dev-channel notes)
"""
import re
import subprocess
import sys

GROUPS = [
    ("New", ("feat", "ui", "ux")),
    ("Fixes", ("fix",)),
    ("Performance", ("perf",)),
    ("Under the hood", ("refactor", "build", "ci", "native", "test", "docs", "chore")),
]
PATTERN = re.compile(r"^(?P<type>[a-zA-Z0-9]+)(?:\([^)]*\))?!?:\s*(?P<text>.+)$")


def subjects(rev_range):
    out = subprocess.run(
        ["git", "log", "--no-merges", "--format=%s", rev_range],
        check=True, capture_output=True, text=True,
    ).stdout
    return [line.strip() for line in out.splitlines() if line.strip()]


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    flat = "--flat" in sys.argv
    rev_range = args[0] if args else "HEAD"
    lines = subjects(rev_range)
    if flat:
        print("\n".join(f"- {s}" for s in lines) or "- Maintenance build")
        return

    buckets = {name: [] for name, _ in GROUPS}
    other = []
    for s in lines:
        m = PATTERN.match(s)
        kind = m.group("type").lower() if m else ""
        text = m.group("text") if m else s
        for name, kinds in GROUPS:
            if kind in kinds:
                buckets[name].append(text[:1].upper() + text[1:])
                break
        else:
            other.append(s)
    if other:
        buckets["Under the hood"].extend(other)

    sections = []
    for name, _ in GROUPS:
        if buckets[name]:
            sections.append(f"### {name}\n" + "\n".join(f"- {t}" for t in buckets[name]))
    print("\n\n".join(sections) or "- Maintenance release")


if __name__ == "__main__":
    main()
