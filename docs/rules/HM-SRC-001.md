# HM-SRC-001: Unresolved merge conflict

**Severity:** ERROR · **Default:** on · **Validator:** `MergeConflictValidator`

A file still has the markers that Git writes into it when a merge has a conflict.

## Why it matters

Java code with markers doesn't compile, but YAML, SQL, Markdown and properties files go unnoticed until something reads them.

## Reported

`src/main/resources/application.properties`:

<pre><code>&lt;&lt;&lt;&lt;&lt;&lt;&lt; HEAD
server.port=8080
=======
server.port=9090
&gt;&gt;&gt;&gt;&gt;&gt;&gt; feature/port
</code></pre>

## Not reported

`src/main/resources/application.properties`:

```properties
server.port=9090
```

## How to fix it

Decide which side is right, or combine both, and delete the three marker lines. `git diff --check` finds what is left.

## Good to know

The default scan includes files ending in `.js`, `.ts`, `.css`, `.py`, `.gradle`, `.kts`, `.sh`, `.toml` or `Dockerfile`. It also covers JSX, TSX, Vue, Go, templates, configuration and documentation. Extension matching ignores case. Files named `Jenkinsfile`, `Makefile`, `.env.example`, `.gitattributes` or `CODEOWNERS` are scanned as well.

A line with only `=======` can underline a heading in Markdown, AsciiDoc or reStructuredText, so it counts only inside a conflict.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-SRC-001"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-SRC-001` or `<disabledRules>` in the [pom](../configuration.md).
