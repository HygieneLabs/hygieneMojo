#!/usr/bin/env python3
"""Keeps one comment on each pull request of a contributor. It says what happens next, and whose turn it is.
It also starts checks again that only failed because Maven Central refused a download.

  helper-bot.py              writes and updates the comments
  helper-bot.py --dry-run    only prints them

Needs GH_REPO, and gh with a token. The comments are written with BOT_TOKEN when it is set.
"""
import os
import re
import subprocess
import sys
import time
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from pathlib import Path

from pulls import NEWCOMERS, checks, failed, gh, pull_requests, state
from reasons import problems
from restart import log, restart_refused

MAINTAINERS = {"OWNER", "MEMBER", "COLLABORATOR"}
MARKER = re.compile(r"<!-- helper-bot ([a-z]+) ([a-z]+) -->")
# github tells nobody about these, so they get a new comment. all others only change the old one
LOUD = {"conflict", "failed", "merged"}
MAX_ISSUES = 3
MAX_LINES = 15
# the job in ci.yml that runs untested-lines.py
COVERAGE = "Build (JDK 21, ubuntu-latest)"

def local_commands():
    rows = re.findall(r"^\| ([^|]+) \|[^|]+\| ([^|]*)\|$", Path("CONTRIBUTING.md").read_text(encoding="utf-8"), re.MULTILINE)
    return {name: command.strip() for name, command in rows if "`" in command}


def failed_list(pr):
    commands = local_commands()
    lines = []
    for check in sorted(failed(pr), key=lambda c: c["name"]):
        command = next((c for name, c in commands.items() if check["name"].startswith(name)), "")
        # the pull request can rename its checks, so nothing in there may become a link or call somebody
        name = re.sub(r"[^\w .,()/-]", "", check["name"])[:80]
        lines.append(f"- [{name}]({check['detailsUrl']})" + (f", on your machine: {command}" if command else ""))
    return "\n".join(lines)


def what_failed(pr, repo):
    """The failed tests, compile errors and so on, with their messages. Most of them are in the logs of several checks."""
    # checks of other apps have no log here
    jobs = sorted((c for c in failed(pr) if (c["checkSuite"] or {}).get("workflowRun")), key=lambda c: c["name"])
    with ThreadPoolExecutor(8) as pool:
        logs = list(pool.map(lambda job: log(job["databaseId"], repo), jobs))
    found = {}
    for problem in (p for text in logs for p in problems(text)):
        found.setdefault(problem[0], problem)
    if not found:
        return ""
    shown = []
    for problem in found.values():
        if shown and sum(map(len, shown)) + len(problem) > MAX_LINES:
            break
        shown.append(problem)
    more = len(found) - len(shown)
    return ("\n\nThis is in the logs:\n\n```text\n" + "\n".join("\n  ".join(problem) for problem in shown) + "\n```"
            + (f"\n\nThere {'is' if more == 1 else 'are'} {more} more in there." if more else ""))


def untested(pr, repo):
    """The new lines that no unit test reaches. They come from untested-lines.py."""
    # that job runs the code of the pull request, so only files of the pull request are taken from it
    files = {f["path"] for f in pr["files"]["nodes"]}
    lines = [f"- `{note['path'].rsplit('/', 1)[-1]}`, " + (f"line {note['start_line']}" if note["start_line"] == note["end_line"]
                                                        else f"lines {note['start_line']} to {note['end_line']}")
             for check in checks(pr) if check["name"] == COVERAGE and check["conclusion"] == "SUCCESS"
             for note in gh(f"repos/{repo}/check-runs/{check['databaseId']}/annotations")
             if note["title"] == "No unit test reaches this" and note["path"] in files and "`" not in note["path"]]
    if not lines:
        return ""
    return ("\n\nNo unit test reaches these new lines yet:\n\n" + "\n".join(lines)
            + f"\n\nA test for them would help the review. They are marked under [Files changed](https://github.com/{repo}/pull/{pr['number']}/files)."
              " If one of them can't be tested well, that's fine.")


def conflict(pr, repo):
    text = f"""**Your turn:** this pull request has a conflict with `main`. GitHub doesn't start the checks until it is solved.

```bash
git fetch https://github.com/{repo}.git main
git merge FETCH_HEAD
# fix the files that git names, then
git add -A
git commit --no-edit
git push
```"""
    if any(f["path"] == "CHANGELOG.md" for f in pr["files"]["nodes"]):
        text += f"""

You changed CHANGELOG.md, so the conflict is probably there. Run `git checkout --theirs CHANGELOG.md` after the merge and put your entry into a [file of its own](https://github.com/{repo}/blob/HEAD/changelog.d/README.md)."""
    return text


def next_issues(login, repo):
    def issues(query):
        return [i for i in gh(f"repos/{repo}/issues?state=open&per_page=100&{query}") if "pull_request" not in i]

    # the bot for "take" allows no more than that
    if len(issues(f"assignee={login}")) >= MAX_ISSUES:
        return ""
    free = [i for label in ("good first issue", "help wanted") for i in issues(f"assignee=none&labels={label.replace(' ', '%20')}")
            if all(l["name"] != "needs decision" for l in i["labels"])]
    # a normal link would leave a "mentioned this" on each of these issues
    lines = list(dict.fromkeys(f"- [#{i['number']}](https://redirect.github.com/{repo}/issues/{i['number']}) {i['title']}"
                               for i in free))[:MAX_ISSUES]
    return "\n\nIf you want to do another one, these are free:\n\n" + "\n".join(lines) if lines else ""


def impact(pr, repo):
    """What the change does in real projects. The numbers come from compare-findings.py."""
    # that job runs the code of the pull request, so only numbers for projects that we know are taken from it
    listed = [line.split()[0] for line in Path(".github/real-projects.txt").read_text(encoding="utf-8").splitlines()
              if line and line[0] != "#"]
    known = {project.split("/")[1]: project for project in listed}
    counts = {}
    for check in checks(pr):
        if check["name"] != "Compare the findings" or check["conclusion"] != "SUCCESS":
            continue
        for note in gh(f"repos/{repo}/check-runs/{check['databaseId']}/annotations"):
            if note["title"] == "Findings in real projects":
                counts = {known[name]: (int(new), int(gone)) for name, new, gone
                          in re.findall(r"([\w.-]+): (\d{1,6}) new, (\d{1,6}) gone", note["message"], re.ASCII) if name in known}
    if not counts:
        return ""

    def total(kind, one, many):
        projects = [project for project, count in counts.items() if count[kind]]
        number = sum(count[kind] for count in counts.values())
        return f"{number} {one if number == 1 else many} in {', '.join(projects)}" if number else ""

    changes = [text for text in (total(1, "finding less", "findings less"), total(0, "new one", "new ones")) if text]
    text = f"\n\nI tried your change on {len(counts)} real projects. "
    if not changes:
        return text + "It causes no new false alarms there."
    return text + f"It makes a difference: {' and '.join(changes)}."


def ago(**units):
    return f"{datetime.now(timezone.utc) - timedelta(**units):%Y-%m-%dT%H:%M:%SZ}"


def exists(url):
    # github pages remembers for some minutes that a file is missing, but not for a new address
    question = urllib.request.Request(f"{url}?{time.time():.0f}", method="HEAD")
    try:
        with urllib.request.urlopen(question, timeout=20):
            return True
    except OSError:
        return False


def badge(address, repo):
    line = f"[![HygieneMojo contributor]({address})](https://github.com/{repo})"
    return f"\n\nThis badge is yours:\n\n{line}\n\nTo show it on your GitHub profile, copy this line:\n\n```markdown\n{line}\n```"


def merged(pr, repo):
    """The thanks. For a first pull request None as long as the website doesn't have the badge, then a later run says them."""
    login = pr["author"]["login"]
    # several can be merged at the same time, so only the ones before this one count
    earlier = gh("graphql", "-f", "query=query($q: String!) { search(type: ISSUE, query: $q) { issueCount } }",
                 "-f", f"q=repo:{repo} is:pr is:merged author:{login} merged:<{pr['mergedAt']}")["data"]["search"]["issueCount"]
    text = "Merged, thank you!"
    if earlier:
        text += f" You have {earlier + 1} merged pull requests here now."
    else:
        text += " This is your first merged pull request here, congratulations!"
        # website.yml makes the badge right after the merge, that takes a minute or two
        owner, name = repo.split("/")
        address = f"https://{owner.lower()}.github.io/{name}/badges/{login}.svg"
        if exists(address):
            text += badge(address, repo)
        elif pr["mergedAt"] > ago(hours=1):
            return None
    try:
        text += impact(pr, repo)
    except subprocess.CalledProcessError as error:
        # the thanks are more important
        print(f"::warning::#{pr['number']}: {error}")
    return text + next_issues(login, repo)


def message(pr, now, repo):
    files = f"https://github.com/{repo}/blob/HEAD"
    login = pr["author"]["login"]
    if now == "merged":
        thanks = merged(pr, repo)
        return thanks and f"@{login} {thanks}"

    text = f"Hi @{login}, I'm console-mojoAdmin, the helper bot of this project."
    if pr["authorAssociation"] in NEWCOMERS:
        text += " Welcome, and thank you for the pull request!"
        body = pr["body"] or ""
        if "## What and why" not in body or "## Testing" not in body:
            text += (f" One small thing: please use the headings of [our template]({files}/.github/PULL_REQUEST_TEMPLATE.md)"
                     " in the description. It makes the review faster.")
    text += "\n\n" + {
        "conflict": lambda: conflict(pr, repo),
        "start": lambda: "**Our turn:** the checks wait for a maintainer, who has to start them. GitHub asks for that when an"
                         " account is new. This can take a while, and there is nothing to do for you.",
        "running": lambda: "The checks are running, this takes a few minutes.",
        "merging": lambda: "This is approved, thank you! GitHub merges it by itself as soon as all checks have passed. There is"
                           " nothing to do for you. If you push again, it needs a new approval.",
        "restarted": lambda: "**Our turn:** Maven Central refused a download, so some checks failed. That has nothing to do"
                             " with your change. I have started them again, there is nothing to do for you.",
        "refused": lambda: "**Our turn:** Maven Central refused downloads several times in a row, so some checks failed. That has"
                           " nothing to do with your change. A maintainer starts them again later.",
        "failed": lambda: f"**Your turn:** not all checks passed.\n\n{failed_list(pr)}{what_failed(pr, repo)}\n\n"
                          f"[CONTRIBUTING.md]({files}/CONTRIBUTING.md#checks-on-a-pull-request) explains each check."
                          " If a failure has nothing to do with your change, just say so here.",
        "review": lambda: "**Your turn:** the review asks for changes, and they are still open. Push them to the same branch,"
                          " and ask here if something is unclear. Only merging `main` or moving the changelog entry isn't enough.",
        "answered": lambda: "**Our turn:** all checks passed, and there is something new since the review asked for changes."
                            " A maintainer looks at it again. If you haven't done everything from the review yet, just push the rest.",
        "draft": lambda: "All checks passed. This is still a draft, so press **Ready for review** when you want one.",
        "green": lambda: "**Our turn:** all checks passed. A maintainer reviews this next, there is nothing to do for you until then.",
        "approved": lambda: "**Our turn:** this is approved and all checks passed. A maintainer merges it next.",
    }[now]()
    if now in ("draft", "green", "answered"):
        text += untested(pr, repo)
    return text + "\n\n<sub>I update this comment when something changes. A person reviews the code.</sub>"


def update(pr, repo, refused, token, dry_run):
    now = state(pr, refused)
    if now is None:
        return
    # a stranger can copy the marker
    mine = [c for c in pr["comments"]["nodes"]
            if c["author"] and c["author"]["__typename"] == "Bot" and MARKER.match(c["body"])]
    before, told = MARKER.match(mine[-1]["body"]).groups() if mine else ("none", "none")
    if now == "merged" and before in ("none", "merged"):
        return

    text = message(pr, now, repo)
    if text is None:
        print(f"#{pr['number']}: waits for the badge")
        return
    loud = now in LOUD and now != told
    # after good news, the next problem is a new one
    told = now if now in LOUD else "none" if now in ("green", "answered", "approved") else told
    body = f"<!-- helper-bot {now} {told} -->\n" + text
    if mine and mine[-1]["body"].strip() == body.strip():
        return

    print(f"#{pr['number']}: {before} -> {now}, {'new comment' if loud or not mine else 'changed comment'}")
    if dry_run:
        print(body + "\n")
        return
    comments = f"repos/{repo}/issues/{pr['number']}/comments"
    if mine and not loud:
        gh("-X", "PATCH", f"repos/{repo}/issues/comments/{mine[-1]['databaseId']}", "-f", f"body={body}", token=token)
        return
    gh(comments, "-f", f"body={body}", token=token)
    for old in mine:
        gh("-X", "DELETE", f"repos/{repo}/issues/comments/{old['databaseId']}", token=token)


def main():
    if sys.argv[1:] not in ([], ["--dry-run"]):
        sys.exit(__doc__)
    repo = os.environ["GH_REPO"]
    dry_run = bool(sys.argv[1:])
    opened, done = pull_requests(repo)
    refused = restart_refused(repo, {pr["headRefOid"] for pr in opened}, dry_run)
    problems = 0
    for pr in opened + [pr for pr in done if pr["mergedAt"] > ago(days=1)]:
        author = pr["author"]
        if not author or author["__typename"] != "User" or pr["authorAssociation"] in MAINTAINERS:
            continue
        try:
            update(pr, repo, refused, os.environ.get("BOT_TOKEN"), dry_run)
        except subprocess.CalledProcessError as error:
            # the others should get their comment anyway
            print(f"::error::#{pr['number']}: {error}")
            problems += 1
    sys.exit(1 if problems else 0)


if __name__ == "__main__":
    main()
