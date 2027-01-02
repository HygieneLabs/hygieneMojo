#!/usr/bin/env python3
"""Reminds the maintainers of the next release, and shows the text for it.

  release-reminder.py              opens an issue when changes wait for a week or a milestone is done, closes it after the release
  release-reminder.py --dry-run    only prints it

Needs GH_REPO, and gh with a token. The issue is written with BOT_TOKEN when it is set.
"""
import os
import sys
from datetime import datetime, timedelta, timezone

from changelog import NAME, files, section
from pulls import find_issue, gh, owners

TITLE = "Time for a release"
MARKER = "<!-- release-reminder"
WAIT = timedelta(days=7)
# github takes 65536 characters
MAX_TEXT = 60_000


def next_version(last):
    """Fixes alone make 0.8.1 out of 0.8.0, everything else 0.9.0."""
    major, minor, patch = map(int, last.split("."))
    kinds = {NAME.fullmatch(f.name)[2] for f in files() if NAME.fullmatch(f.name)}
    return f"{major}.{minor}.{patch + 1}" if kinds <= {"fixed", "security"} else f"{major}.{minor + 1}.0"


def text(last, date, milestones, repo):
    waiting, version = len(files()), next_version(last)
    out = [f"{MARKER} {last} -->",
           f"{owners()} {waiting} {'change waits' if waiting == 1 else 'changes wait'} since {last} ({date:%-d %B %Y}). Users don't have them yet."]
    for milestone in milestones:
        left = milestone["open_issues"]
        link = f"[{milestone['title']}]({milestone['html_url']})"
        out.append(f"The milestone {link} " + (f"still has {left} open {'issue' if left == 1 else 'issues'}." if left else "is done."))
    out.append(f"The first step is a pull request with the new version. [RELEASING.md](https://github.com/{repo}/blob/HEAD/RELEASING.md) has all of them.")
    entries = section(version).replace("`" * 4, "")
    if len(entries) > MAX_TEXT:
        entries = entries[:MAX_TEXT].rsplit("\n", 1)[0] + "\n…\n"
    # in a block of code, otherwise all issues in there would get a "mentioned this"
    out.append(f"<details><summary>The text for the release</summary>\n\n````markdown\n{entries}````\n\n</details>")
    out.append("<sub>I close this issue after the release. If you close it, I don't ask again before the next one.</sub>")
    return "\n\n".join(out)


def main():
    if sys.argv[1:] not in ([], ["--dry-run"]):
        sys.exit(__doc__)
    repo, token, dry_run = os.environ["GH_REPO"], os.environ.get("BOT_TOKEN"), bool(sys.argv[1:])
    release = gh(f"repos/{repo}/releases/latest")
    last, date = release["tag_name"].removeprefix("v"), datetime.fromisoformat(release["published_at"].replace("Z", "+00:00"))
    milestones = [m for m in gh(f"repos/{repo}/milestones?state=open") if m["closed_issues"]]
    issue = find_issue(repo, MARKER)
    is_open = bool(issue) and issue["state"] == "open"

    if not files():
        print("Nothing to release")
        if is_open and not dry_run:
            gh("-X", "PATCH", f"repos/{repo}/issues/{issue['number']}", "-f", "state=closed", token=token)
        return
    due = datetime.now(timezone.utc) - date >= WAIT or any(not m["open_issues"] for m in milestones)
    if not due and not is_open:
        print(f"{len(files())} changes since {last}, it isn't time yet")
        return
    if issue and not is_open and issue["body"].startswith(f"{MARKER} {last} "):
        print(f"A maintainer has closed #{issue['number']}, no reminder before the next release")
        return

    body = text(last, date, milestones, repo)
    if dry_run:
        print(body)
    elif not issue:
        print(gh(f"repos/{repo}/issues", "-f", f"title={TITLE}", "-f", f"body={body}", token=token)["html_url"])
    elif not is_open or issue["body"].replace("\r\n", "\n").strip() != body.strip():
        gh("-X", "PATCH", f"repos/{repo}/issues/{issue['number']}", "-f", "state=open", "-f", f"body={body}", token=token)
        print(f"Updated {issue['html_url']}")


if __name__ == "__main__":
    main()
