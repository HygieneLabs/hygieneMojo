#!/usr/bin/env python3
"""Tells the maintainers when a pull request changes files that run on other computers or steer the build.

  look-closely.py              writes one comment on each of these pull requests
  look-closely.py --dry-run    only prints them

Needs GH_REPO, and gh with a token. The comments are written with BOT_TOKEN when it is set.
"""
import os
import re
import sys

from pulls import gh, owners, pull_requests

MARKER = "<!-- look-closely -->"
MAINTAINERS = {"OWNER", "MEMBER", "COLLABORATOR"}
# workflows, the build, and what an ai agent or an editor does without asking
SENSITIVE = re.compile(r"(\.github|\.mvn|\.devcontainer|\.vscode|\.claude|\.cursor)/.*"
                       r"|(pom\.xml|mvnw|mvnw\.cmd|action\.yml|AGENTS\.md|CLAUDE\.md|\.mcp\.json|hygiene-build\.json)"
                       r"|.*\.(jar|class|exe|dll|so|dylib)", re.DOTALL)
MAX_FILES = 10


def paths(pr, repo):
    found = [f["path"] for f in pr["files"]["nodes"]]
    page = 1
    # the list of pulls.py ends at 100, and nobody should be able to hide a file behind many others
    while len(found) >= 100 * page:
        page += 1
        found += [f["filename"] for f in gh(f"repos/{repo}/pulls/{pr['number']}/files?per_page=100&page={page}")]
    return found


def text(files):
    # the pull request chooses the names
    names = [f"`{re.sub(r'[^ -~]|`', '', f)[:100]}`" for f in files[:MAX_FILES]]
    more = f" and {len(files) - MAX_FILES} more" if len(files) > MAX_FILES else ""
    return (f"{MARKER}\n{owners()} please look closely here, before you start the checks or merge. This changes files that run on other"
            f" computers or steer the build: {', '.join(names)}{more}.\n\n"
            "<sub>This is only a reminder for the review. It doesn't say that something is wrong.</sub>")


def main():
    if sys.argv[1:] not in ([], ["--dry-run"]):
        sys.exit(__doc__)
    repo, token = os.environ["GH_REPO"], os.environ.get("BOT_TOKEN")
    for pr in pull_requests(repo)[0]:
        author = pr["author"]
        if not author or author["__typename"] != "User" or pr["authorAssociation"] in MAINTAINERS:
            continue
        files = [f for f in paths(pr, repo) if SENSITIVE.fullmatch(f)]
        # a stranger can copy the marker
        old = next((c for c in pr["comments"]["nodes"]
                    if c["author"] and c["author"]["__typename"] == "Bot" and c["body"].startswith(MARKER)), None)
        body = text(files) if files else None
        if (old["body"].replace("\r\n", "\n").strip() if old else None) == body:
            continue
        print(f"#{pr['number']}: {body or 'nothing of that left'}")
        if sys.argv[1:]:
            continue
        if not old:
            gh(f"repos/{repo}/issues/{pr['number']}/comments", "-f", f"body={body}", token=token)
        elif body:
            gh("-X", "PATCH", f"repos/{repo}/issues/comments/{old['databaseId']}", "-f", f"body={body}", token=token)
        else:
            gh("-X", "DELETE", f"repos/{repo}/issues/comments/{old['databaseId']}", token=token)


if __name__ == "__main__":
    main()
