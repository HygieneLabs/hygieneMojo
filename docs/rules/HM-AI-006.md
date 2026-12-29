# HM-AI-006: Maven command names something that does not exist

**Severity:** WARNING · **Default:** on · **Validator:** `MavenCommandValidator`

An instruction file for AI agents, such as `AGENTS.md` or `CLAUDE.md`, contains a Maven command that names a module or profile the project does not have. An unknown module is a WARNING and an unknown profile is an INFO. Unknown profiles are not reported if a parent POM is unavailable.

## Why it matters

The agent runs the command as written. It fails, or an unknown profile is skipped and the build does less than expected.

## Reported

`AGENTS.md`, in a project without a `legacy` module:

```markdown
Run `mvn test -pl legacy` before you commit.
```

## Not reported

`AGENTS.md`, in a project with a `core` module:

```markdown
Run `mvn test -pl core` before you commit.
```

## How to fix it

Update the command to use a module or profile that exists, or remove it.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-AI-006"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-AI-006` or `<disabledRules>` in the [pom](../configuration.md).