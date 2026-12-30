# HM-AI-006: Outdated Maven command in an AI agent file

**Severity:** INFO / WARNING · **Default:** on · **Validator:** `AgentCommandsValidator`

An instruction file for AI agents, such as `AGENTS.md` or `CLAUDE.md`, has a `mvn` or `mvnw` command that names a profile (`-P`), a module (`-pl`) or a test class (`-Dtest=`, `-Dit.test=`) that the project doesn't have. A module is a WARNING, a profile and a test class are an INFO.

Only code blocks and inline code are read.

## Why it matters

An agent follows these files word for word. After a rename, it runs a command that fails, or it tests the wrong thing.

## Reported

`pom.xml`:

```xml
<profiles>
  <profile>
    <id>integration-tests</id>
  </profile>
</profiles>
```

`AGENTS.md`:

```markdown
Run `./mvnw verify -P integration` before a pull request.
```

### A module that is gone

`AGENTS.md`:

```markdown
Build one module with `mvn package -pl legacy-api`.
```

## Not reported

`pom.xml`:

```xml
<profiles>
  <profile>
    <id>integration-tests</id>
  </profile>
</profiles>
```

`AGENTS.md`:

```markdown
Run `./mvnw verify -P integration-tests`, or `mvn package -pl <module>`.
```

## What is skipped

- Placeholders and variables such as `<module>` or `${name}`, and optional names such as `-P?ci`.
- Commands with `-f`, and commands after `cd`.
- Lists, patterns and exclusions after `-Dtest=` and `-Dit.test=`, and names that are only an example, such as `ClassName` or `MyTest`.
- Profiles, when a parent pom isn't available. Profiles in `settings.xml` are not known, because it is different on every machine.

## How to fix it

Change the command to the current name, or remove it.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-AI-006"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-AI-006` or `<disabledRules>` in the [pom](../configuration.md).
