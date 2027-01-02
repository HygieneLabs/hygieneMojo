#!/usr/bin/env python3
"""Writes the news of the last seven days into the discussions: what is new, who is new, and which easy issues are free.

  weekly-news.py              writes them
  weekly-news.py --dry-run    only prints them

Needs GH_REPO, gh with a token, and a clone with the whole history.
"""
import json
import os
import re
import subprocess
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

from changelog import NAME
from contributors import maintainers, people
from pulls import gh

TITLE = "News of the week"
MAX_NEW, MAX_FIXED, MAX_ISSUES, WIDTH = 10, 3, 5, 250
QUERY = """query($owner: String!, $name: String!) { repository(owner: $owner, name: $name) { id
  discussionCategories(first: 20) { nodes { id slug } }
  discussions(first: 20, orderBy: {field: CREATED_AT, direction: DESC}) { nodes { title createdAt author { __typename } } } } }"""
CREATE = """mutation($repo: ID!, $category: ID!, $title: String!, $body: String!) { createDiscussion(input: {
  repositoryId: $repo, categoryId: $category, title: $title, body: $body}) { discussion { url } } }"""


def git(*args):
    return subprocess.run(["git", *args], check=True, stdout=subprocess.PIPE, encoding="utf-8").stdout


def entries():
    """The new files in changelog.d by their kind, each with its first sentence. A release deletes them, so some are only in the history."""
    # only the merges on main, what a pull request renames before that doesn't count
    main = ("log", "--first-parent", "-m", "--no-renames")
    found = {}
    for name in dict.fromkeys(git(*main, "--since=7.days", "--diff-filter=A", "--name-only", "--format=", "--", "changelog.d").split()):
        match = NAME.fullmatch(name.split("/")[-1])
        if not match:
            continue
        if Path(name).is_file():
            text = Path(name).read_text(encoding="utf-8")
        else:
            deleted = git(*main, "-1", "--diff-filter=D", "--format=%H", "--", name).strip()
            text = git("show", f"{deleted}^:{name}")
        line = re.split(r"(?<=[.!?])\s", re.sub(r" \(#\d+\)", "", " ".join(text.split()).removeprefix("- ")))[0]
        found.setdefault(match[2], []).append(line if len(line) <= WIDTH else line[:WIDTH].rsplit(" ", 1)[0] + " …")
    return found


def listed(lines, most):
    more = len(lines) - most
    return "\n".join([f"- {line}" for line in lines[:most]] + ([f"- and {more} more"] if more > 0 else []))


def text(repo):
    week = f"{datetime.now(timezone.utc) - timedelta(days=7):%Y-%m-%dT%H:%M:%SZ}"
    everybody = people(repo)
    merged = sum(date >= week for person in everybody for date in person["merged"])
    if not merged:
        return None
    found = entries()
    out = [f"{merged} pull {'request was' if merged == 1 else 'requests were'} merged in the last seven days. Thank you to everybody who helped!"]
    if new := found.get("added", []) + found.get("changed", []):
        out += ["## New", listed(new, MAX_NEW)]
    if fixed := found.get("security", []) + found.get("fixed", []):
        out += ["## Fixed", listed(fixed, MAX_FIXED)]
    out.append(f"All of this is on `main` and reaches you with the next version on Maven Central, if it isn't there yet. The whole list is in"
               f" [changelog.d](https://github.com/{repo}/tree/HEAD/changelog.d) and the [changelog](https://github.com/{repo}/blob/HEAD/CHANGELOG.md).")
    team = maintainers()
    if first := [p["login"] for p in everybody if min(p["merged"]) >= week and p["login"].lower() not in team]:
        # without an @, they already got a mail from the helper bot
        names = [f"[{login}](https://github.com/{login})" for login in first]
        out += ["## First pull request here", "Welcome, " + (" and ".join([", ".join(names[:-1]), names[-1]]) if names[1:] else names[0]) + "!"]
    easy = gh("-X", "GET", "search/issues", "-F", f"per_page={MAX_ISSUES}", "-F",
              f'q=repo:{repo} is:issue is:open no:assignee label:"good first issue" -label:"needs decision"')["items"]
    if easy:
        # a normal link would leave a "mentioned this" on each of these issues
        issues = [f"[{i['title']}](https://redirect.github.com/{repo}/issues/{i['number']})" for i in easy]
        out += ["## Would you like to help?", "These are good to start with, and nobody works on them yet:", listed(issues, MAX_ISSUES),
                "Write `take` on one of them, and it is yours."]
    return "\n\n".join(out)


def main():
    if sys.argv[1:] not in ([], ["--dry-run"]):
        sys.exit(__doc__)
    repo = os.environ["GH_REPO"]
    body = text(repo)
    if not body:
        print("Nothing was merged")
        return
    title = f"{TITLE}, {datetime.now(timezone.utc):%-d %B %Y}"
    if sys.argv[1:]:
        print(f"{title}\n\n{body}")
        return
    owner, name = repo.split("/")
    here = gh("graphql", "-f", f"query={QUERY}", "-f", f"owner={owner}", "-f", f"name={name}")["data"]["repository"]
    recent = f"{datetime.now(timezone.utc) - timedelta(days=5):%Y-%m-%dT%H:%M:%SZ}"
    if any(d["title"].startswith(TITLE) and d["createdAt"] > recent and d["author"] and d["author"]["__typename"] == "Bot"
           for d in here["discussions"]["nodes"]):
        print("This week has its news already")
        return
    category = next(c["id"] for c in here["discussionCategories"]["nodes"] if c["slug"] == "announcements")
    # not with gh() of pulls.py, it would ask a second time after an empty answer and write the news twice
    done = subprocess.run(["gh", "api", "graphql", "-f", f"query={CREATE}", "-f", f"repo={here['id']}", "-f", f"category={category}",
                           "-f", f"title={title}", "-f", f"body={body}"], check=True, stdout=subprocess.PIPE, encoding="utf-8")
    print(json.loads(done.stdout)["data"]["createDiscussion"]["discussion"]["url"])


if __name__ == "__main__":
    main()
