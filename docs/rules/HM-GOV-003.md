# HM-GOV-003: Incomplete .gitignore

**Severity:** WARNING / INFO · **Default:** on · **Validator:** `GitignoreValidator`

There is no `.gitignore`, or it doesn't cover something that should not be committed: `target/` and `.env` (WARNING), or `*.class` (when `target/` isn't already ignored), `*.log`, `*.iml`, `.idea/`, private keys and local configuration (INFO). Each missing pattern is one finding.

In a build with modules, the `target/` of each module has to be ignored too. A `/target/` in the root `.gitignore` only covers the root, so it is enough there together with a `.gitignore` in each module that ignores its own `target/`.

## Why it matters

Build output makes every diff longer, and an `.env` or a key in the repository is a leaked credential.

## Reported

`.gitignore`:

```gitignore
target/
```

## Not reported

`.gitignore`:

```gitignore
target/
*.class
*.log

.idea/
*.iml

.env
*.pem
*.key
application-local.properties
application-local.yml
```

## How to fix it

Copy the missing lines from the example. A wider pattern such as `.env*` counts too. With `additionalRequiredGitignorePatterns` you can ask for more.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-GOV-003"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-GOV-003` or `<disabledRules>` in the [pom](../configuration.md).
