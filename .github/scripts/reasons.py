"""Finds what went wrong in the log of a failed check: failed tests, compile errors and so on, with their messages."""
import re

WIDTH, LINES = 300, 8

# job, step and time in front of each line, and colors. gh writes the escape character as ^[
NOISE = re.compile(r"^[^\t\n]*\t[^\t\n]*\t\ufeff?\S+Z ?|(?:\x1b|\^\[)\[[0-9;]*m", re.MULTILINE)
# the folder of the repository, on linux and on windows
FOLDER = re.compile(r"/?(?:/home/runner/work|[A-Z]:[/\\]a)[/\\]([^/\\\s]+)[/\\]\1[/\\]")
SPELLING = re.compile(r"^error: (`.+` should be .+)\n\s*╭▸ (.+)", re.MULTILINE)
PAGE = re.compile(r"^Warning: (.+)\n\s*╭─\[ (.+?) \]", re.MULTILINE)
BUILD = re.compile(r"^\[INFO\] Building: (\S+)[/\\]pom\.xml\n((?:(?!\[INFO\] Building: ).*\n)*?)\[INFO\] +\1\S* \.+ FAILED", re.MULTILINE)


def between(log, start, end):
    return "\n".join(re.findall(rf"^{start}.*\n((?:(?!{end}).*\n)*)", log, re.MULTILINE))


def split(text, start):
    """A problem starts where start matches. The lines below belong to it, except for other ones of maven."""
    found = []
    for line in text.splitlines():
        if match := re.match(start, line):
            found.append([line[match.end():]])
        elif found and line.strip() and not re.match(r"\[[A-Z]+\]", line):
            found[-1].append(line)
    return found


def compiler(log):
    if "COMPILATION ERROR" not in log:
        return []
    # a warning fails the build too, and then the error doesn't say which one
    found = split(between(log, r"\[[A-Z]+\] COMPILATION (?:ERROR|WARNING)", r"\[INFO\] \d+ (?:error|warning)"), r"\[(?:ERROR|WARNING)\] (?=\S)")
    return [problem for problem in found if not problem[0].endswith("-Werror specified")]


def tests(log):
    return split(between(log, r"\[ERROR\] (?:Failures|Errors): ", r"\[ERROR\] Tests run:"), r"\[ERROR\]   (?=\w)")


def builds(log):
    return [[f"src/it/{name}", *re.sub(r"^\[INFO\] +", "", text, flags=re.MULTILINE).split("\n")] for name, text in BUILD.findall(log)]


def coverage(log):
    return [[line] for line in re.findall(r"Rule violated for .+", log)]


def java_format(log):
    return [[f"{file} has another format"] for file in re.findall(r"^\[ERROR\] +(\S+\.java)$", between(log, r".* had format violations:", "##"), re.MULTILINE)]


def spelling(log):
    return [[f"{place} {words}"] for words, place in SPELLING.findall(log)]


def website(log):
    return [[f"docs/{place} {text}"] for text, place in PAGE.findall(log)]


def findings(log):
    return [[line] for line in re.findall(r"^\[ERROR\]   (\[HM-.+)", log, re.MULTILINE)]


def commits(log):
    return [[f"The commit message \"{line}\" doesn't follow Conventional Commits"]
            for line in between(log, "These commits don't follow Conventional Commits", "##").splitlines()]


def others(log):
    return [[line] for line in re.findall(r"^##\[error\](?!Process completed)(.+)", log, re.MULTILINE)]


def clean(line):
    """The code of the pull request can write anything into the log, so nothing may end the block of code around it."""
    line = re.sub(r"(\.java):\[(\d+),\d+\]", r"\1:\2", FOLDER.sub("", line)).replace("`", "'").replace("\ufffd", "")
    line = "".join(c if c.isprintable() else " " for c in line).rstrip()
    return line if len(line) <= WIDTH else line[:WIDTH - 1] + "…"


def problems(log):
    """One list of lines for each problem. Empty when the log says nothing that is known here."""
    # steps that run after the failed one say nothing about it
    log = NOISE.sub("", log).split("##[error]Process completed with exit code")[0]
    for kind in (compiler, tests, builds, coverage, java_format, spelling, website, findings, commits, others):
        found = [[line for line in map(clean, problem) if line.strip()][:LINES] for problem in kind(log)]
        if found := [problem for problem in found if problem]:
            return found
    return []
