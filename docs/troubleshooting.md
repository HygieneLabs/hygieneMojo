# Troubleshooting

Common problems when adding HygieneMojo to a project, and how to fix each one. If your problem is not listed here, check [CI integration](ci.md) and [Configuration](configuration.md) first, then open an issue with the exact command you ran and the full error output.

## The build fails with findings I did not expect

**Symptom:** the first run reports many violations and the build stops.

**Cause:** `hygiene:check` fails on error-severity findings by default (`failOnError` is `true`), and a project that has never been scanned usually has some.

**Fix:** look at the report under `target/` to see which rules fired, then either fix the findings or adopt HygieneMojo gradually: set `failOnError` to `false` while you work through the backlog, or use a [baseline](existing-projects.md) so only new findings fail the build. See the failure behaviour options in [Configuration](configuration.md).

## Warnings fail my build

**Symptom:** the build fails even though every finding is only a warning.

**Cause:** `failOnWarning` has been set to `true` in the plugin configuration.

**Fix:** remove that setting or set it back to `false` (the default) if warnings should be advisory only. Keep it `true` only when the project is ready to treat warnings as errors.

## HygieneMojo does not run at all

**Symptom:** the build passes and there is no HygieneMojo report in the
log.

**Cause:** the plugin is only declared in `pluginManagement`, or the
`check` goal is bound to a phase the build does not reach.

**Fix:** add the plugin to the `build` section as in the
[quick start](https://github.com/HygieneLabs/hygieneMojo#quick-start).
When no phase is set, `check` runs in `validate`, so it runs first in
every `mvn verify`. Declaring the plugin only in `pluginManagement`
does not run it.

## The baseline branch is not found

**Symptom:** with baseline mode on, the log shows a warning like
`HygieneMojo: baseline mode could not compare with 'main', ...` and findings
you expected baseline mode to hide are reported anyway. This is not an
error: the build continues and reports all findings.

**Cause:** baseline mode compares your working tree with the branch named by
`baselineBranch` (default `main`). In CI the checkout is often shallow, or
the branch was never fetched, so there is nothing to compare with.
HygieneMojo then logs the warning and reports every finding.

**Fix:** fetch the branch before the build. In GitHub Actions, check out the
full history:

```yaml
- uses: actions/checkout@v7
  with:
    fetch-depth: 0
```

Also check that `baselineBranch` names a branch that exists, for example
`-Dhygiene.baselineBranch=main`. See [Existing
projects](existing-projects.md) for how baseline mode works.

## Findings in generated or vendored files

**Symptom:** findings point into generated sources or a vendored directory
that your team does not maintain by hand.

**Cause:** HygieneMojo scans the files in the repository, including
vendored and generated code. Baseline mode does help here: files that
did not change since the baseline branch are left out, so an old
finding in unchanged vendored code is suppressed (the log says
"1 finding(s) in unchanged code suppressed").

**Fix:** skip the directory by name with `additionalSkipDirectories`:

```xml
<configuration>
  <additionalSkipDirectories>
    <directory>vendor</directory>
  </additionalSkipDirectories>
</configuration>
```

For a single finding in a file you cannot skip as a whole, use a waiver with
a `file` pattern, for example `"file": "src/legacy/**"` in
`hygiene-waivers.json`. See [Existing projects](existing-projects.md) for
the waiver format and how patterns match paths.

## The SARIF upload is rejected in GitHub Actions

**Symptom:** the code-scanning upload step fails with a permission error.

**Cause:** uploading SARIF needs the `security-events: write` permission, which the default `GITHUB_TOKEN` may not have.

**Fix:** add the permission to the job, as shown in [CI integration](ci.md). On a fork pull request the token is read-only, so guard the upload step with a condition if you accept contributions from forks.

## Java version errors when the plugin starts

**Symptom:** the build fails before scanning with a class-file or unsupported-version error.

**Cause:** HygieneMojo needs Java 17 or newer, but Maven is running on an older JDK.

**Fix:** run `mvn -v` to see which JDK Maven uses, then point `JAVA_HOME` at a JDK 17+ installation. In CI, set the Java version explicitly, for example with `actions/setup-java` as in [CI integration](ci.md).

## Building one module with `-pl`, or resuming with `-rf`

**Symptom:** `mvn verify -pl app -am` or a resumed build with `-rf :app`
reports findings for modules you did not ask to build, or misses the
repository-wide checks.

**Cause:** Maven only runs the lifecycle for the modules in the reactor you
selected. HygieneMojo runs in each of those modules; repository-wide checks
run in the root, so if the root is not part of the selected reactor they do
not run at all, and with `-am` the modules your selection depends on are
checked too.
The log warns: "the other repository-wide checks did not run in this
build, because the project Maven was started from is not part of it".

**Fix:** include the root when you want the repository-wide checks, for
example `mvn verify -pl .,app -am`. When you resume with `-rf`, the modules
before the resume point are skipped, including their checks; run a full
`mvn verify` before merging so every module is checked once.

## No SBOM is found, although the build creates one

**Symptom:** HM-GOV-004 reports `No SBOM found in the build output`, even
though your build does generate an SBOM.

**Cause:** the `check` goal runs in the `validate` phase by default, which
is before the phase in which an SBOM plugin (for example CycloneDX or SPDX)
writes the SBOM. On a clean build there is no SBOM yet when HygieneMojo
looks.

**Fix:** bind the SBOM check to a phase after the SBOM is created, or run
HygieneMojo in a later phase for that execution. [Supply chain
checks](supply-chain.md) explains which phase each supply-chain check
needs. Also make sure the SBOM is written to the build directory (`target`
by default), where HM-GOV-004 looks.

## The README shows an old version, but HM-GOV-006 reports nothing

**Symptom:** the README shows an old version, but HM-GOV-006 reports
nothing, often only in CI.

**Cause:** HM-GOV-006 compares the README with the newest release tag,
not with the pom. Without tags it reports nothing. A shallow CI
checkout usually does not fetch tags, so the rule has no release
version to compare with.

**Fix:** fetch the tags in CI, for example with `fetch-depth: 0` in
`actions/checkout`, then update the version in the README if the rule
reports it.

## The vulnerability check cannot reach OSV

**Symptom:** with `checkVulnerabilities` on, the report contains an INFO
finding like `Dependencies were not checked for known vulnerabilities:
OSV could not be queried (...)`, or the check is skipped because Maven is
running offline.

**Cause:** the vulnerability check queries OSV.dev. Without internet
access, behind a proxy, or with Maven's `-o` offline flag, the query
cannot run. HygieneMojo then reports that the
dependencies were not checked and lets the build continue.

**Fix:** the check does not use the proxy from `settings.xml`. Pass the
proxy on the command line instead:

```bash
mvn verify -Dhttps.proxyHost=proxy.example.com -Dhttps.proxyPort=8080
```

You can also point `osvApiUrl` at an internal mirror. In an environment
that must stay offline, turn the check off there with
`-Dhygiene.checkVulnerabilities=false` and run it in CI instead. See
[Supply chain checks](supply-chain.md).

## A finding is wrong

**Symptom:** a finding does not apply to your code, or the reported
problem is not really there.

**Cause:** some rules are heuristics and can misjudge unusual code.

**Fix:** first check the rule page linked from the finding; it explains
how the check decides and often shows the intended fix. If the finding is
correct but accepted for now, record a waiver with a reason and an expiry
date (see [Existing projects](existing-projects.md)). If it is simply
wrong, please open a false-positive report with the smallest example that
triggers it, so the rule can be fixed.

## Still stuck?

Open an issue and include:

- the HygieneMojo and Maven versions (`mvn -v` output),
- the exact command or CI step that failed,
- the relevant part of your `pom.xml` plugin configuration, and
- the full error message, with any secrets removed.
