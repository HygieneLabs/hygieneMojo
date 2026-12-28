#!/usr/bin/env python3
"""Makes the page docs/architecture.md of the website from ARCHITECTURE.md.

  architecture.py

website.yml and the job "Docs" in ci.yml run it before they build the pages. Nothing of it is committed, so there is only one text to change.
"""
import re
import sys
from pathlib import Path

SOURCE = Path("ARCHITECTURE.md")
PAGE = Path("docs/architecture.md")
START, END = "<!-- text -->\n", "<!-- end -->"
CODE = "https://github.com/HygieneLabs/hygieneMojo/blob/main/"


def link(match):
    """The page is in docs, one folder below the original."""
    to = match[1]
    if re.match(r"[a-z]+:|#", to):
        return match[0]
    return f"]({to[len('docs/'):] if to.startswith('docs/') else CODE + to})"


def body(text):
    # the page has its own title
    lines, fence = text.partition("\n")[2].splitlines(), False
    for i, line in enumerate(lines):
        if line.startswith("```"):
            fence = not fence
        elif not fence:
            # a page has one title, so every other heading goes one step down
            line = re.sub(r"^(#{1,5}) ", r"#\1 ", line)
            lines[i] = re.sub(r"\]\(([^)\s]+)\)", link, line)
    return "\n".join(lines).strip()


def main():
    if len(sys.argv) > 1:
        sys.exit(__doc__)
    text = PAGE.read_text(encoding="utf-8")
    if START not in text or END not in text:
        sys.exit(f"{PAGE} needs the lines {START.strip()} and {END}, the text goes between them")
    text = text.partition(START)[0] + START + "\n" + body(SOURCE.read_text(encoding="utf-8")) + "\n\n" + END + text.partition(END)[2]
    PAGE.write_text(text, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
