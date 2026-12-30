# HM-SCM-001: Commit message without a type

**Severity:** WARNING · **Default:** off, turn it on with `-Dhygiene.validateCommits=true` · **Validator:** `ConventionalCommitValidator`

One of the last commits doesn't follow [Conventional Commits](https://www.conventionalcommits.org): `type(scope): description`. Merge commits and the messages git writes for `git revert` and for reverting a revert are fine.

## Why it matters

With a common form, tools can write the changelog and find the next version, and people find a change faster.

## Reported

Commit messages:

```text
Fixed the login
```

### Unknown commit type

Commit messages:

```text
update: login page
```

## Not reported

Commit messages:

```text
fix(login): accept passwords with spaces
feat: export orders as CSV
```

### Two scopes

Commit messages:

```text
feat(api,web): add login
fix(@acme/ui): handle null
```

### Breaking change and merge commit

Commit messages:

```text
feat!: drop support for Java 11
Merge branch 'main' into feat/login
```

## How to fix it

Write the type first, for example `feat`, `fix`, `docs` or `test`. `git commit --amend` changes the last message, as long as it isn't pushed. `allowedCommitTypes` sets the types that you accept, `commitCheckCount` (20) how many commits are checked.

## Good to know

If you squash pull requests, the title of the pull request becomes the message.

In [baseline mode](../existing-projects.md#baseline-mode), only the commits that your branch adds are checked.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-SCM-001"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-SCM-001` or `<disabledRules>` in the [pom](../configuration.md).
