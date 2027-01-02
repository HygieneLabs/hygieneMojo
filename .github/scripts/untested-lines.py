#!/usr/bin/env python3
"""Marks the new lines in src/main/java that no unit test reaches. ci.yml runs it after the tests.

  untested-lines.py <commit>    compares with this commit, and needs target/site/jacoco/jacoco.xml

GitHub shows the marks under "Files changed", and the helper bot lists them in its comment.
"""
import re
import subprocess
import sys
import xml.etree.ElementTree as ElementTree

CODE = "src/main/java/"
REPORT = "target/site/jacoco/jacoco.xml"
# github shows ten for each step
MAX_MARKS = 10


def new_lines(commit):
    diff = subprocess.run(["git", "diff", "--unified=0", "--no-color", "--no-ext-diff", "--src-prefix=a/", "--dst-prefix=b/", commit, "--", CODE],
                          check=True, stdout=subprocess.PIPE, encoding="utf-8", errors="replace").stdout
    found, file = {}, None
    for line in diff.splitlines():
        if line.startswith("+++ "):
            file = line.removeprefix("+++ b/")
        elif match := re.match(r"@@ -\S+ \+(\d+)(?:,(\d+))? @@", line):
            start = int(match[1])
            found.setdefault(file, set()).update(range(start, start + int(match[2] or 1)))
    return found


def reached():
    """For each file the lines with code, and whether a test reaches them."""
    return {f"{CODE}{package.get('name')}/{file.get('name')}": {int(line.get("nr")): line.get("ci") != "0" for line in file.iter("line")}
            for package in ElementTree.parse(REPORT).iter("package") for file in package.iter("sourcefile")}


def parts(new, code):
    """Joins the lines to parts from first to last. A line that a test reaches ends a part, an empty line or a comment doesn't."""
    found, last = [], None
    for number in sorted(code):
        if code[number]:
            last = None
        elif number in new:
            if last is None:
                found.append([number, number])
            last = found[-1][1] = number
    return found


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    code = reached()
    found = [(file, *part) for file, new in sorted(new_lines(sys.argv[1]).items()) for part in parts(new, code.get(file, {}))]
    # the longest ones first, a single line is often only the catch of an error that can't be tested well
    for file, start, end in sorted(found, key=lambda f: f[1] - f[2])[:MAX_MARKS]:
        print(f"::notice file={file},line={start},endLine={end},title=No unit test reaches this::A test for it would help, if that is possible.")
    print(f"{len(found)} new parts that no unit test reaches")


if __name__ == "__main__":
    main()
