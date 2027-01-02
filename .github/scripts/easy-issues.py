#!/usr/bin/env python3
"""Tells the maintainers when new contributors find too few free issues with the label "good first issue".

  easy-issues.py              opens an issue about it, and closes it when there are enough again
  easy-issues.py --dry-run    only prints it

Needs GH_REPO, and gh with a token. The issue is written with BOT_TOKEN when it is set.
"""
import os
import re
import sys
from pathlib import Path

from pulls import find_issue, gh

TITLE = "Easy issues are running out"
MARKER = "<!-- easy-issues -->"
# not the same number, otherwise the issue opens and closes all the time
TOO_FEW, ENOUGH = 3, 5
MAX_IDEAS = 10


def free_issues(repo, label):
    found = gh(f"repos/{repo}/issues?state=open&assignee=none&per_page=100&labels={label.replace(' ', '%20')}")
    return [i for i in found if "pull_request" not in i and all(l["name"] != "needs decision" for l in i["labels"])]


def text(easy, others, repo):
    owners = " ".join(re.findall(r"@[\w/-]+", Path(".github/CODEOWNERS").read_text(encoding="utf-8")))
    count = {0: "No issue", 1: "Only one issue"}.get(len(easy), f"Only {len(easy)} issues")
    out = [MARKER, f"{owners} {count} with the label `good first issue` {'is' if len(easy) < 2 else 'are'} free."
           " New contributors look for them first."]
    if others:
        # a normal link would leave a "mentioned this" on each of these issues
        ideas = "\n".join(f"- [#{i['number']}](https://redirect.github.com/{repo}/issues/{i['number']}) {i['title']}"
                          # new features are rarely easy
                          for i in sorted(others, key=lambda i: any(l["name"] == "enhancement" for l in i["labels"]))[:MAX_IDEAS])
        out.append("These are free too, but for people with more experience. Maybe one of them is easy enough, or a part of it"
                   f" can be an issue of its own:\n\n{ideas}")
    out.append(f"<sub>I close this issue when {ENOUGH} are free. If you close it, I don't ask again until you reopen it.</sub>")
    return "\n\n".join(out)


def main():
    if sys.argv[1:] not in ([], ["--dry-run"]):
        sys.exit(__doc__)
    repo, token = os.environ["GH_REPO"], os.environ.get("BOT_TOKEN")
    easy = free_issues(repo, "good first issue")
    issue = find_issue(repo, MARKER)
    is_open = bool(issue) and issue["state"] == "open"
    print(f"{len(easy)} free issues with the label good first issue")
    if len(easy) >= (ENOUGH if is_open else TOO_FEW):
        if is_open and not sys.argv[1:]:
            gh("-X", "PATCH", f"repos/{repo}/issues/{issue['number']}", "-f", "state=closed", token=token)
            print(f"Closed {issue['html_url']}")
        return

    if issue and not is_open:
        closed_by = gh(f"repos/{repo}/issues/{issue['number']}")["closed_by"]
        # the bot only closes it when there are enough, a person closes it to switch it off
        if not closed_by or closed_by["type"] != "Bot":
            print(f"The warning is switched off, a maintainer has closed #{issue['number']}")
            return
    known = {i["number"] for i in easy}
    body = text(easy, [i for i in free_issues(repo, "help wanted") if i["number"] not in known], repo)
    if sys.argv[1:]:
        print(body)
    elif not issue:
        print(gh(f"repos/{repo}/issues", "-f", f"title={TITLE}", "-f", f"body={body}", token=token)["html_url"])
    elif not is_open or issue["body"].replace("\r\n", "\n").strip() != body.strip():
        gh("-X", "PATCH", f"repos/{repo}/issues/{issue['number']}", "-f", "state=open", "-f", f"body={body}", token=token)
        print(f"Updated {issue['html_url']}")


if __name__ == "__main__":
    main()
