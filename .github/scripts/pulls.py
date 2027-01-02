"""What GitHub knows about the pull requests and issues, for helper-bot.py, merge-plan.py, waiting.py and easy-issues.py."""
import json
import os
import re
import subprocess
import time
from pathlib import Path

NEWCOMERS = {"FIRST_TIMER", "FIRST_TIME_CONTRIBUTOR", "NONE"}
FINE = {"SUCCESS", "SKIPPED", "NEUTRAL"}

FIELDS = """number title isDraft mergeable reviewDecision authorAssociation mergedAt body headRefOid
  author { login __typename }
  autoMergeRequest { enabledAt }
  labels(first: 20) { nodes { name } }
  files(first: 100) { nodes { path } }
  comments(last: 100) { nodes { databaseId body createdAt author { login __typename } } }
  reviews(last: 50) { nodes { state submittedAt commit { oid } author { login __typename } } }
  commits(last: 1) { nodes { commit { committedDate checkSuites(first: 50) { nodes { conclusion } }
    statusCheckRollup { contexts(first: 100) { nodes {
    ... on CheckRun { databaseId name status conclusion detailsUrl checkSuite { workflowRun { workflow { name } } } } } } } } } }"""
QUERY = """query($owner: String!, $name: String!) { repository(owner: $owner, name: $name) {
  open: pullRequests(states: OPEN, last: 50) { nodes { %s } }
  merged: pullRequests(states: MERGED, first: 20, orderBy: {field: UPDATED_AT, direction: DESC}) { nodes { %s } }
} }""" % (FIELDS, FIELDS)


def gh(*args, token=None):
    env = {**os.environ, "GH_TOKEN": token} if token else None
    # now and then the answer of github is empty. asking again is fine, writing a comment again is not
    asks = args[0] == "graphql" or not {"-X", "-f"} & set(args)
    for wait in (3, 10, 0) if asks else (0,):
        done = subprocess.run(["gh", "api", *args], stdout=subprocess.PIPE, encoding="utf-8", env=env)
        try:
            if done.returncode == 0:
                return json.loads(done.stdout) if done.stdout or asks else None
        except ValueError:
            pass
        time.sleep(wait)
    raise subprocess.CalledProcessError(done.returncode, done.args)


def owners():
    """Who gets a mail when a bot has something for the maintainers."""
    return " ".join(re.findall(r"(?<!\S)@[\w/-]+", Path(".github/CODEOWNERS").read_text(encoding="utf-8")))


def find_issue(repo, marker):
    """The issue that a bot keeps, its text starts with the marker."""
    page = 1
    while True:
        found = gh(f"repos/{repo}/issues?state=all&per_page=100&page={page}")
        for issue in found:
            # a stranger can copy the marker
            if issue["user"] and issue["user"]["type"] == "Bot" and (issue["body"] or "").startswith(marker):
                return issue
        if len(found) < 100:
            return None
        page += 1


def pull_requests(repo):
    owner, name = repo.split("/")
    # github finds out about conflicts only when somebody asks, and needs a moment for it
    for wait in (5, 10, 20, 0):
        found = gh("graphql", "-f", f"query={QUERY}", "-f", f"owner={owner}", "-f", f"name={name}")["data"]["repository"]
        if not wait or all(pr["mergeable"] != "UNKNOWN" for pr in found["open"]["nodes"]):
            break
        time.sleep(wait)
    for pr in found["open"]["nodes"]:
        pr["waitsForAuthor"] = waits_for_author(pr, repo)
    return found["open"]["nodes"], found["merged"]["nodes"]


def checks(pr):
    rollup = pr["commits"]["nodes"][0]["commit"]["statusCheckRollup"]
    return [c for c in rollup["contexts"]["nodes"] if c.get("name")] if rollup else []


def waits_for_start(pr):
    """Checks that a maintainer has to start don't show up in checks(), only their suites are there."""
    return any(suite["conclusion"] == "ACTION_REQUIRED" for suite in pr["commits"]["nodes"][0]["commit"]["checkSuites"]["nodes"])


def of_ci(check):
    return ((check["checkSuite"] or {}).get("workflowRun") or {}).get("workflow", {}).get("name") == "CI"


def changes(commit, repo):
    """The lines that a commit changes compared to main, and apart from them the texts for the changelog."""
    code, entries = {}, {}
    for file in gh(f"repos/{repo}/compare/HEAD...{commit}")["files"]:
        name = file["filename"]
        # big and binary files have no patch
        lines = [line.rstrip() for line in file.get("patch", f"+{file['sha']}").split("\n") if line[:1] in "+-" and line[1:].strip()]
        if name == "CHANGELOG.md" or name.startswith("changelog.d/"):
            text = "".join(line[1:].removeprefix("- ") for line in lines if line[0] == "+")
            # an entry often gets the number of its issue when it moves
            entries[name] = re.sub(r"\(#\d+\)|\s", "", text)
        else:
            code[name] = lines
    return code, entries


def same_changes(before, after, repo):
    """Merging main and moving the changelog entry to its own file change nothing. A new text for the entry does."""
    (code, entries), (new_code, new_entries) = changes(before, repo), changes(after, repo)
    known = "\n".join(entries.values())
    return code == new_code and all(text in known for name, text in new_entries.items() if name != "CHANGELOG.md")


def waits_for_author(pr, repo):
    """True when a review asks for changes, and since then the author has neither said nor changed anything."""
    asked = max((r for r in pr["reviews"]["nodes"] if r["state"] == "CHANGES_REQUESTED"), key=lambda r: r["submittedAt"], default=None)
    if pr["reviewDecision"] != "CHANGES_REQUESTED" or not asked or not asked["commit"]:
        return False
    said = [c["createdAt"] for c in pr["comments"]["nodes"] if c["author"] == pr["author"]]
    # an answer to a line of the review
    said += [r["submittedAt"] for r in pr["reviews"]["nodes"] if r["author"] == pr["author"] and r["submittedAt"]]
    if any(date > asked["submittedAt"] for date in said):
        return False
    before, now = asked["commit"]["oid"], pr["headRefOid"]
    try:
        return before == now or same_changes(before, now, repo)
    except subprocess.CalledProcessError as error:
        # better a review too many than an author who waits for nothing
        print(f"::warning::#{pr['number']}: {error}")
        return False


def state(pr, refused):
    """refused has the commits whose checks only failed because of a download, see restart.py"""
    ci = [c for c in checks(pr) if of_ci(c)]
    if pr["mergedAt"]:
        return "merged"
    if pr["mergeable"] == "UNKNOWN":
        return None
    if pr["mergeable"] == "CONFLICTING":
        return "conflict"
    if not ci and waits_for_start(pr):
        return "start"
    if not ci or any(c["status"] != "COMPLETED" for c in ci):
        return "merging" if pr["autoMergeRequest"] and pr["reviewDecision"] == "APPROVED" else "running"
    if failed(pr):
        only_ci = all(of_ci(c) for c in failed(pr))
        # with a wrong address in there, the download of maven fails too
        wrapper = any(f["path"].startswith((".mvn/", "mvnw")) for f in pr["files"]["nodes"])
        return refused.get(pr["headRefOid"], "failed") if only_ci and not wrapper else "failed"
    if pr["waitsForAuthor"]:
        return "review"
    if pr["isDraft"]:
        return "draft"
    return {"APPROVED": "approved", "CHANGES_REQUESTED": "answered"}.get(pr["reviewDecision"], "green")


def failed(pr):
    broken = [c for c in checks(pr) if c["status"] == "COMPLETED" and c["conclusion"] not in FINE]
    # this one only sums up the others
    return [c for c in broken if c["name"] != "CI passed"] or broken
