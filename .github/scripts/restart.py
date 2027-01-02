"""Starts CI again when it only failed because Maven Central refused a download."""
import re
import subprocess
from functools import cache

from pulls import gh

# maven and curl, for too many requests and for a server that is down. mvnw doesn't say why it can't download maven
REFUSED = re.compile(r"\[ERROR\].* from/to .*status code: (429|50[0234])|curl: .* returned error: (429|50[0234])"
                     r"|(wget|curl): Failed to fetch https://repo\.maven\.apache\.org/")
MAX_ATTEMPTS = 3


@cache
def log(job, repo):
    command = ["gh", "run", "view", "--repo", repo, "--job", str(job), "--log-failed"]
    # empty when github has deleted an old log
    return subprocess.run(command, stdout=subprocess.PIPE, encoding="utf-8", errors="replace").stdout


def restart_refused(repo, commits, dry_run):
    """Looks at the newest commit of main and at these ones. Returns "restarted" or "refused" for those that had bad luck."""
    main = gh(f"repos/{repo}/commits?per_page=1")[0]["sha"]
    unlucky = {}
    for run in gh(f"repos/{repo}/actions/workflows/ci.yml/runs?status=failure&per_page=50")["workflow_runs"]:
        if run["head_sha"] not in commits | {main}:
            continue
        jobs = gh(f"repos/{repo}/actions/runs/{run['id']}/jobs?per_page=100")["jobs"]
        # the last one only sums up the others
        broken = [j for j in jobs if j["conclusion"] not in ("success", "skipped") and j["name"] != "CI passed"]
        if not broken or not all(REFUSED.search(log(j["id"], repo)) for j in broken):
            continue
        again = run["run_attempt"] < MAX_ATTEMPTS
        if again and not dry_run:
            try:
                gh("-X", "POST", f"repos/{repo}/actions/runs/{run['id']}/rerun-failed-jobs")
            except subprocess.CalledProcessError as error:
                print(f"::warning::{error}")
                again = False
        print(f"{run['html_url']}: Maven Central refused a download, {'starting again' if again else 'giving up'}")
        unlucky[run["head_sha"]] = "restarted" if again else "refused"
    return unlucky
