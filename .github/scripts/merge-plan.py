#!/usr/bin/env python3
"""Keeps one issue with a plan: which pull requests can be merged, in which order, and which ones touch the same lines.

  merge-plan.py              writes the issue
  merge-plan.py --dry-run    only prints it

Needs GH_REPO, gh with a token, and a clone with the whole history. The issue is written with BOT_TOKEN when it is set.
It merges the pull requests in memory only, and never runs or checks out anything from them.
"""
import os
import re
import subprocess
import sys

from pulls import find_issue, gh, pull_requests, state
from restart import restart_refused

TITLE = "Merge plan"
MARKER = "<!-- merge-plan -->"
SKIP = {"do not merge"}
# entries belong into changelog.d, so this conflict goes away without a decision
IGNORED = {"CHANGELOG.md"}
READY = {"approved": "approved", "green": "needs a review", "answered": "needs another review, the last one asked for changes"}
OURS = {"start": "the checks wait for a click on **Approve and run**",
        "refused": "Maven Central refused downloads, the checks have to be started again"}
THEIRS = {"conflict": "has a conflict with `main` in {}", "failed": "a check fails", "review": "the review asks for changes"}
RUNNING = {"running", "merging", "restarted", None}


def git(*args, ok=(0,)):
    done = subprocess.run(["git", *args], stdout=subprocess.PIPE, encoding="utf-8", errors="replace")
    if done.returncode not in ok:
        raise subprocess.CalledProcessError(done.returncode, ["git", *args])
    return done.stdout


def merge(ours, theirs):
    """Returns the commit of the merge, and the files that have a conflict. Then the commit is None."""
    # 1 means conflicts, the files stand behind the tree
    tree, *files = git("merge-tree", "--write-tree", "--name-only", "--no-messages", "-z", ours, theirs, ok=(0, 1)).split("\0")[:-1]
    if files:
        return None, set(files)
    person = ["-c", "user.name=plan", "-c", "user.email=plan@localhost"]
    return git(*person, "commit-tree", tree, "-p", ours, "-p", theirs, "-m", "plan").strip(), set()


class Plan:
    def __init__(self, prs, refused, main):
        self.prs = {pr["number"]: pr for pr in prs}
        self.states = {n: state(pr, refused) for n, pr in self.prs.items()}
        self.main = main
        heads, self.broken = {}, {}
        for n, pr in self.prs.items():
            merged, self.broken[n] = merge(main, pr["headRefOid"])
            # with the newest main when that works, so that only the two pull requests are compared
            heads[n] = merged or pr["headRefOid"]
        self.clashes = {}
        for a in sorted(self.prs):
            for b in sorted(n for n in self.prs if n > a):
                files = merge(heads[a], heads[b])[1] - self.broken[a] - self.broken[b] - IGNORED
                if files:
                    self.clashes[a, b] = files
        self.order, self.later = self.find_order()

    def clash(self, a, b):
        return self.clashes.get((min(a, b), max(a, b)), set())

    def try_order(self, numbers):
        """Merges them one after the other. Returns what worked, and the files with a conflict for the rest."""
        tip, order, later = self.main, [], {}
        for n in numbers:
            merged, files = merge(tip, self.prs[n]["headRefOid"])
            if merged:
                tip = merged
                order.append(n)
            else:
                later[n] = files
        return order, later

    def find_order(self):
        def by_age(n):
            return self.states[n] != "approved", n

        ready = [n for n in self.prs if self.states[n] in READY]
        # who is in nobody's way goes first, so that as many as possible fit together
        left, numbers = list(ready), []
        while left:
            numbers.append(min(left, key=lambda n: (sum(bool(self.clash(n, o)) for o in left), by_age(n))))
            left.remove(numbers[-1])
        order, later = self.try_order(numbers)
        # the approved ones can be merged right away, so they come first when that works too
        nicer, _ = self.try_order(sorted(order, key=by_age))
        return (nicer if len(nicer) == len(order) else order), later


def names(files):
    """Only the file names, the code first, and nothing in them that could become a link, call somebody or break the drawing."""
    ordered = sorted(files, key=lambda f: (f in IGNORED, not f.startswith("src/main/"), not f.startswith("src/"), f))
    clean = [name for name in dict.fromkeys(re.sub(r"[^\w.-]", "", f.rsplit("/", 1)[-1])[:60] for f in ordered) if name] or ["some files"]
    return clean[0] + (f" and {len(clean) - 1} more" if len(clean) > 1 else "")


def drawing(plan):
    if len(plan.order) < 2 and not plan.clashes:
        return ""
    shown = set(plan.order) | set(plan.later) | {n for pair in plan.clashes for n in pair}
    lines = ["flowchart LR", '    main(["main"])']
    for n in sorted(shown):
        kind = "ready" if n in plan.order else "ours" if plan.states[n] in OURS or n in plan.later else "theirs"
        lines.append(f'    p{n}["{n}"]:::{kind}')
    before = "main"
    for n in plan.order:
        lines.append(f"    {before} ==> p{n}")
        before = f"p{n}"
    for (a, b), files in plan.clashes.items():
        lines.append(f'    p{a} -. "{names(files)}" .- p{b}')
    lines += ["    classDef ready fill:#2da44e,stroke:#1a7f37,color:#ffffff",
              "    classDef ours fill:#54aeff,stroke:#0969da,color:#0a3069",
              "    classDef theirs fill:#eac54f,stroke:#9a6700,color:#3b2300"]
    dotted = (" A dotted line joins two pull requests that change the same lines of a file. Whoever is merged second has to"
              " solve a conflict. Blue comes later or waits for a maintainer, yellow waits for its author.")
    return ("## As a picture\n\n```mermaid\n" + "\n".join(lines) + "\n```\n\n"
            "Green is ready, and the thick arrows are the order." + (dotted if plan.clashes else "") + "\n")


def text(plan):
    def listed(numbers, about, ordered=False):
        return "\n".join(f"{f'{i}.' if ordered else '-'} #{n}\n{'   ' if ordered else '  '}{about(n)}" for i, n in enumerate(numbers, 1))

    def others(n):
        found = [f"#{o}" for o in plan.prs if o != n and plan.clash(n, o)]
        return f", touches the same lines as {', '.join(found)}" if found else ""

    out = [MARKER, "What can be merged next, and what is in the way. The bot tries all merges after each change and updates this page."
           " It is a suggestion, a maintainer decides.\n"]
    if plan.order:
        out.append("## Ready, in this order\n")
        out.append(listed(plan.order, lambda n: READY[plan.states[n]] + others(n), ordered=True) + "\n")
        if len(plan.order) > 1:
            out.append("I tried it: in this order, they all go in without a conflict.\n")
    else:
        out.append("Nothing is ready to merge right now.\n")
    if plan.later:
        out.append("## Ready, but not together with the ones above\n")
        out.append(listed(plan.later, lambda n: f"gets a conflict in {names(plan.later[n])}{others(n)}") + "\n")
    for title, about in (("## Waiting for a maintainer", OURS), ("## Waiting for the author", THEIRS)):
        found = [n for n in sorted(plan.prs) if plan.states[n] in about]
        if found:
            out += [title + "\n", listed(found, lambda n: about[plan.states[n]].format(names(plan.broken[n])) + others(n)) + "\n"]
    running = [n for n in sorted(plan.prs) if plan.states[n] in RUNNING]
    if running:
        out += ["## Checks still running\n", "\n".join(f"- #{n}" for n in running) + "\n"]
    picture = drawing(plan)
    if picture:
        out.append(picture)
    out.append("<sub>Drafts are not in the plan. Close this issue to switch the plan off, reopen it to switch it on again.</sub>")
    return "\n".join(out)


def main():
    if sys.argv[1:] not in ([], ["--dry-run"]):
        sys.exit(__doc__)
    repo = os.environ["GH_REPO"]
    dry_run = bool(sys.argv[1:])
    issue = find_issue(repo, MARKER)
    if issue and issue["state"] == "closed":
        print(f"The plan is switched off, #{issue['number']} is closed")
        return

    opened = [pr for pr in pull_requests(repo)[0]
              if not pr["isDraft"] and not SKIP & {label["name"] for label in pr["labels"]["nodes"]}]
    remote = f"https://github.com/{repo}.git"
    git("fetch", "--quiet", "--no-tags", remote, "HEAD", *(f"refs/pull/{pr['number']}/head" for pr in opened))
    tip = git("ls-remote", remote, "HEAD").split()[0]
    # the helper bot starts them again, this only has to know which ones they are
    refused = restart_refused(repo, {pr["headRefOid"] for pr in opened}, dry_run=True)
    body = text(Plan(opened, refused, tip))

    if dry_run:
        print(body)
    elif not issue:
        print(gh(f"repos/{repo}/issues", "-f", f"title={TITLE}", "-f", f"body={body}", token=os.environ.get("BOT_TOKEN"))["html_url"])
    elif issue["body"].replace("\r\n", "\n").strip() != body.strip():
        gh("-X", "PATCH", f"repos/{repo}/issues/{issue['number']}", "-f", f"body={body}", token=os.environ.get("BOT_TOKEN"))
        print(f"Updated {issue['html_url']}")


if __name__ == "__main__":
    main()
