# Instructions for AI agents

HygieneMojo is a Maven plugin that checks the repository of a project. Java 17, no runtime dependencies. People who use AI tools are welcome here, see [AI_POLICY.md](AI_POLICY.md).

## Commands

```bash
./mvnw test -Dtest=WaiverTest     # one test class, a few seconds
./mvnw test                       # all unit tests
./mvnw verify                     # unit tests, integration builds, coverage. has to pass before a pull request
python3 .github/scripts/changelog.py check
```

On Windows, use `mvnw.cmd`.

## Where things are

| Path | Content |
|------|---------|
| `src/main/java/.../HygieneMojo.java` | the goal `check`, runs everything |
| `src/main/java/.../validator` | one class for each check, and their helpers |
| `src/main/java/.../report` | JSON and SARIF. `SarifReportWriter` has the list of all rules |
| `src/main/java/.../spi`, `model` | used by custom rules of other people, so don't break them |
| `src/it` | real Maven builds, checked by `verify.groovy` |
| `src/fuzz` | fuzz tests |
| `docs/rules` | a page for each rule. `RulePagesTest` runs the examples on them |

[ARCHITECTURE.md](ARCHITECTURE.md) explains the design, with a checklist for a new check. [docs/decisions](docs/decisions/index.md) says why things are the way they are.

## Rules for the code

- Don't add a dependency that users would get. There are none, on purpose.
- A validator returns findings. It doesn't log, change anything or decide whether the build fails.
- Never put the value of a secret into a message, a log or a test. For examples, use made-up values such as `hunter2hunter2`.
- A change in behaviour needs a test. Look at the test class next to it for the style: JUnit, AssertJ, `@TempDir` and the helpers in `TestProjects`.
- The compiler fails on warnings, and the coverage has to stay at 95 % of lines and 88 % of branches or more.
- Write a comment only where the reason isn't obvious.
- Change only what the task needs. No reformatting, no renaming on the side.

## Rules for a pull request

- Branch from `main`. One topic for each pull request.
- Commit messages follow [Conventional Commits](https://www.conventionalcommits.org), for example `fix(secrets): read values in single quotes`.
- Don't sign commits, descriptions or comments with the name of a tool, such as "Made by X" or "Generated with X". Such a pull request isn't merged.
- A change that users notice needs a file in `changelog.d`, for example `123.fixed.md`. Don't edit `CHANGELOG.md`.
- A new rule needs a page in `docs/rules`, a row in `docs/rules.md` and `ARCHITECTURE.md`, and starts off by default or as a WARNING.
- Don't comment on many issues in a row, and don't claim more than three. The rules are in [CONTRIBUTING.md](CONTRIBUTING.md#keep-it-fair).
- The person who opens the pull request has read the change and can answer questions about it. If nobody has read it yet, open the pull request as a draft. Tell them what you didn't test.
