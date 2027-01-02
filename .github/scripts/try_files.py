#!/usr/bin/env python3
"""Runs the plugin of a pull request on the files that people paste into a comment.

  try_files.py find <folder>               creates a small project for each comment with /try, and says how many there are
  try_files.py run <folder> <plugin>       runs the plugin in each of them and prints the result for try-answer.py

find needs GH_REPO, PR, and gh with a token. run executes the code of the pull request, so it gets no token.
"""
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

# who never had a pull request merged here can only use it on their own
KNOWN = {"OWNER", "MEMBER", "COLLABORATOR", "CONTRIBUTOR"}
# each part can only match in one way, so that a long comment can't keep this busy
FILE = re.compile(r"^/try[ \t]([^\n]+)\n+(`{3,}(?!`)|~{3,}(?!~))[^\n]*\n(.*?)^\2[ \t]*$", re.MULTILINE | re.DOTALL)
PATH = re.compile(r"(?!\.{1,2}(/|$))[\w.@-]+(/(?!\.{1,2}(/|$))[\w.@-]+)*")
OPTION = re.compile(r"-Dhygiene\.[A-Za-z]+=[\w.,/-]+")
MAX_COMMENTS, MAX_FINDINGS, WIDTH = 5, 15, 250

# without these files the plugin has something to say about every project
CLEAN = Path("src/it/clean-project")
POM = ("<project><modelVersion>4.0.0</modelVersion><groupId>com.example</groupId><artifactId>shop</artifactId><version>1.0.0</version>"
       "{properties}{content}</project>\n")
PROPERTIES = ("<properties><project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>"
              "<maven.compiler.release>17</maven.compiler.release></properties>")


def parse(comment):
    """The files of a comment by their path, and the settings. Both are empty when something in it is wrong."""
    files, options = {}, []
    for line, _, content in FILE.findall(comment.replace("\r\n", "\n") + "\n"):
        path, *rest = line.split() or [""]
        if not PATH.fullmatch(path) or not all(OPTION.fullmatch(word) for word in rest):
            return {}, []
        files[path] = content
        options += rest
    return files, options


def allowed(login, association, author):
    return association in KNOWN or login == author


def pom(content):
    """A part of a pom is enough. It starts on the first line, so that the line numbers stay the same."""
    return content if "<project" in content else POM.format(properties="" if "<properties>" in content else PROPERTIES, content=content)


def find(folder):
    repo, number = os.environ["GH_REPO"], os.environ["PR"]

    def gh(path):
        return json.loads(subprocess.run(["gh", "api", "--paginate", "--slurp", path], check=True, stdout=subprocess.PIPE, encoding="utf-8").stdout)

    author = gh(f"repos/{repo}/pulls/{number}")[0]["user"]["login"]
    comments = [c for page in gh(f"repos/{repo}/issues/{number}/comments?per_page=100") for c in page
                if c["body"].startswith("/try") and c["user"] and allowed(c["user"]["login"], c["author_association"], author)]
    created = 0
    for comment in comments[-MAX_COMMENTS:]:
        files, options = parse(comment["body"])
        if not files:
            continue
        project = Path(folder, str(comment["id"]))
        shutil.copytree(CLEAN, project, ignore=shutil.ignore_patterns("src", "pom.xml", "*.groovy", "*.properties"))
        for path, content in {"pom.xml": "", **files}.items():
            file = project / path
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_text(pom(content) if path == "pom.xml" else content, encoding="utf-8")
        Path(folder, f"{comment['id']}.options").write_text("\n".join(options), encoding="utf-8")
        created += 1
    print(f"count={created}")


def result(project, plugin, options):
    done = subprocess.run(["mvn", "-B", "-ntp", f"{plugin}:check", "-Dhygiene.failOnError=false", "-Dhygiene.generateSarif=false", *options],
                          cwd=project, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, encoding="utf-8", errors="replace")
    report = project / "target/hygiene-report.json"
    if not report.is_file():
        lines = [line.replace("[ERROR]", "").strip().replace(f"{project}/", "") for line in done.stdout.splitlines() if line.startswith("[ERROR]")]
        return ["The plugin didn't get to the end:"] + [line for line in lines if line][:4]
    lines = []
    for finding in json.loads(report.read_text(encoding="utf-8"))["findings"]:
        place = finding.get("location") or {}
        where = f" {place['file']}" + (f":{place['startLine']}" if place.get("startLine") else "") if place.get("file") else ""
        lines.append(f"{finding['severity']} {finding['ruleId']}{where}: {finding['message']}")
    more = len(lines) - MAX_FINDINGS
    return (lines[:MAX_FINDINGS] + ([f"and {more} more"] if more > 0 else [])) or ["No findings"]


def run(folder, plugin):
    for project in sorted(p for p in Path(folder).iterdir() if p.is_dir()):
        options = Path(folder, f"{project.name}.options").read_text(encoding="utf-8").split()
        text = "\n".join(line[:WIDTH] for line in result(project, plugin, options))
        escaped = text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
        print(f"::notice title=try {project.name}::{escaped}")


if __name__ == "__main__":
    if sys.argv[1:2] == ["find"] and len(sys.argv) == 3:
        find(sys.argv[2])
    elif sys.argv[1:2] == ["run"] and len(sys.argv) == 4:
        run(*sys.argv[2:])
    else:
        sys.exit(__doc__)
