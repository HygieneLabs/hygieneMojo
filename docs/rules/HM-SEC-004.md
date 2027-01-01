# HM-SEC-004: Secret in the history

**Severity:** ERROR · **Default:** off, turn it on with `-Dhygiene.scanCommitHistory=true` · **Validator:** `CommitHistoryValidator`

A commit of your branch added a secret, and a later one removed it. The files are clean, but the commit isn't. Only commits that are not on `baselineBranch` (`main`) yet are checked. A file that is sensitive by name, such as `server.pem`, `id_rsa`, `app.p12` or `.env`, is also reported when a commit added or changed it and a later one removed that content, even if its content matches no secret pattern. That includes a private key that replaced a certificate in the same file, and a private key in a file that now holds only a public certificate. A version that contains only a public certificate is not reported, just as under HM-SEC-003.

## Why it matters

After the merge, everybody can read the old commit. Before the merge it is still easy to get rid of it.

## Reported

`src/main/resources/application.properties`, on `main`:

```properties
db.user=shop
```

`src/main/resources/application.properties`, in the first commit of your branch:

```properties
db.user=shop
db.password=hunter2hunter2
```

`src/main/resources/application.properties`, in the second commit:

```properties
db.user=shop
db.password=${DB_PASSWORD}
```

## Not reported

`src/main/resources/application.properties`, on `main`:

```properties
db.user=shop
```

`src/main/resources/application.properties`, in the first commit of your branch:

```properties
db.user=shop
db.password=${DB_PASSWORD}
```

## How to fix it

1. Replace the credential.
2. Squash the commits, for example with `git rebase -i main`, and push again with `git push --force-with-lease`.

## Good to know

It needs the history. GitHub's checkout action fetches one commit by default, so set `fetch-depth: 0`. Without the branch to compare with, you get an INFO.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-SEC-004"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-SEC-004` or `<disabledRules>` in the [pom](../configuration.md).
