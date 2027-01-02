#!/usr/bin/env python3
"""The bot for /try. It never runs code of a pull request, that happens in try.yml, which has no rights.

  try-answer.py start     after a comment with /try: starts try.yml again, or explains what is missing
  try-answer.py answer    after try.yml: writes the results under the pull requests

Needs GH_REPO, and gh with a token. start also needs COMMENT, the number of the comment. The comments are written with BOT_TOKEN when it is set.
"""
import os
import re
import sys
import time

from pulls import checks, gh, pull_requests
from try_files import allowed, parse

CHECK = "Try a file"
HELP = """I can't read this. Please write it like here, with one file or several:

````text
/try src/main/resources/application.properties
```properties
db.password=hunter2hunter2
```
````

The name of the file comes first, without a space in it. Settings can stand behind it, for example `-Dhygiene.checkSystemOut=true`. For a `pom.xml`, the part that matters is enough."""


def write(repo, number, comment, text, old=None):
    """One answer for each comment. It changes when the result is a different one."""
    body, token = f"<!-- try {comment} -->\n{text}", os.environ.get("BOT_TOKEN")
    if not old:
        gh(f"repos/{repo}/issues/{number}/comments", "-f", f"body={body}", token=token)
    elif old["body"].replace("\r\n", "\n").strip() != body.strip():
        gh("-X", "PATCH", f"repos/{repo}/issues/comments/{old['databaseId']}", "-f", f"body={body}", token=token)
    else:
        return
    print(f"#{number}: answered {comment}")


def start(repo):
    comment = gh(f"repos/{repo}/issues/comments/{int(os.environ['COMMENT'])}")
    number = int(comment["issue_url"].rsplit("/", 1)[-1])
    pr = gh(f"repos/{repo}/pulls/{number}")
    if pr["state"] != "open" or not allowed(comment["user"]["login"], comment["author_association"], pr["user"]["login"]):
        print("Nothing to do")
        return
    if not parse(comment["body"])[0]:
        write(repo, number, comment["id"], HELP)
        return
    gh(f"repos/{repo}/issues/comments/{comment['id']}/reactions", "-f", "content=eyes", token=os.environ.get("BOT_TOKEN"))
    # a run that is on its way may have read the comments already, so it has to end first
    for _ in range(40):
        runs = gh(f"repos/{repo}/actions/workflows/try.yml/runs?event=pull_request&head_sha={pr['head']['sha']}&per_page=1")["workflow_runs"]
        if not runs or runs[0]["status"] == "completed":
            break
        time.sleep(10)
    if not runs or runs[0]["status"] != "completed" or runs[0]["conclusion"] == "action_required":
        write(repo, number, comment["id"], "I can't try it yet, because the checks of this pull request haven't started. I do it as soon as they run.")
        return
    gh("-X", "POST", f"repos/{repo}/actions/runs/{runs[0]['id']}/rerun")
    print(f"Started {runs[0]['html_url']}")


def clean(text):
    """The code of the pull request makes this text, so nothing may end the block of code around it."""
    lines = ("".join(c if c.isprintable() else " " for c in line.replace("`", "'")).rstrip()[:300] for line in text.split("\n")[:20])
    return "\n".join(lines)


def answer(repo):
    for pr in pull_requests(repo)[0]:
        comments = pr["comments"]["nodes"]
        asked = {c["databaseId"]: c for c in comments if c["body"].startswith("/try") and c["author"]}
        if not asked:
            continue
        for check in checks(pr):
            if check["name"] != CHECK or check["conclusion"] != "SUCCESS":
                continue
            for note in gh(f"repos/{repo}/check-runs/{check['databaseId']}/annotations"):
                match = re.fullmatch(r"try (\d+)", note["title"] or "")
                comment = asked.get(int(match[1])) if match else None
                files = parse(comment["body"])[0] if comment else None
                if not files:
                    continue
                # a stranger can copy the marker
                old = next((c for c in comments if c["author"] and c["author"]["__typename"] == "Bot"
                            and c["body"].startswith(f"<!-- try {match[1]} -->")), None)
                text = (f"@{comment['author']['login']} this is what the plugin from this pull request says about {', '.join(f'`{f}`' for f in files)}:\n\n"
                        f"```text\n{clean(note['message'])}\n```\n\n"
                        "<sub>I try it again after each push, and change this comment when the result is a different one.</sub>")
                write(repo, pr["number"], match[1], text, old)


if __name__ == "__main__":
    if sys.argv[1:] not in (["start"], ["answer"]):
        sys.exit(__doc__)
    {"start": start, "answer": answer}[sys.argv[1]](os.environ["GH_REPO"])
