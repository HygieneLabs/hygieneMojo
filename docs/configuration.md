# Configuration

Every setting can go in the pom or on the command line as `-Dhygiene.<name>`:

```bash
mvn verify -Dhygiene.failOnWarning=true
mvn verify -Dhygiene.validateCommits=true -Dhygiene.commitCheckCount=50
mvn verify -Dhygiene.disabledRules=HM-GOV-003,HM-SEC-002
mvn verify -Dhygiene.skip=true
```

```xml
<configuration>
    <failOnError>true</failOnError>
    <failOnWarning>false</failOnWarning>
    <maxFileSizeMb>10</maxFileSizeMb>
    <checkTodos>true</checkTodos>
    <todoThreshold>20</todoThreshold>
    <suppressWarningsLimit>10</suppressWarningsLimit>
    <noSonarLimit>5</noSonarLimit>
    <disabledTestsLimit>2</disabledTestsLimit>
    <entropyThreshold>4.5</entropyThreshold>
    <validateCommits>true</validateCommits>
    <allowedCommitTypes>
        <type>feat</type>
        <type>fix</type>
        <type>chore</type>
    </allowedCommitTypes>
    <additionalScannedExtensions>
        <extension>.ini</extension>
    </additionalScannedExtensions>
    <additionalSkipDirectories>
        <directory>vendor</directory>
    </additionalSkipDirectories>
</configuration>
```

On the command line, list settings are comma-separated, so a value that itself contains a comma cannot be given this way; for licenses, use SPDX IDs such as `Apache-2.0` instead.

## All settings

| Parameter | Property | Default | Description |
|-----------|----------|---------|-------------|
| `skip` | `hygiene.skip` | `false` | skip all checks |
| `disabledRules` | `hygiene.disabledRules` | | rule IDs to turn off, custom rules included |
| `failOnError` | `hygiene.failOnError` | `true` | fail the build on any ERROR finding |
| `failOnWarning` | `hygiene.failOnWarning` | `false` | also fail on WARNING findings |
| `generateReport` | `hygiene.generateReport` | `true` | write `target/hygiene-report.json` |
| `generateSarif` | `hygiene.generateSarif` | `true` | write `target/hygiene-report.sarif` |
| `githubStepSummary` | `hygiene.githubStepSummary` | `false` | append the findings as a Markdown table to the GitHub Actions job summary |
| `maxFileSizeMb` | `hygiene.maxFileSizeMb` | `10` | large-file threshold |
| `checkSystemOut` | `hygiene.checkSystemOut` | `false` | report console output in main sources |
| `checkPaymentData` | `hygiene.checkPaymentData` | `false` | report credit card numbers and IBANs in all text files, test resources included |
| `checkTodos` | `hygiene.checkTodos` | `false` | count TODO comments |
| `checkExistingHelpers` | `hygiene.checkExistingHelpers` | `false` | report new methods that a library of the project already has |
| `todoThreshold` | `hygiene.todoThreshold` | `20` | TODO count before INFO becomes WARNING |
| `suppressWarningsLimit` | `hygiene.suppressWarningsLimit` | unset | maximum `@SuppressWarnings` and Kotlin `@Suppress` annotations before a WARNING |
| `noSonarLimit` | `hygiene.noSonarLimit` | unset | maximum `NOSONAR` comment markers before a WARNING |
| `disabledTestsLimit` | `hygiene.disabledTestsLimit` | unset | maximum `@Disabled`, JUnit 4 `@Ignore` and TestNG `@Test(enabled = false)` test annotations before a WARNING |
| `entropyDetection` | `hygiene.entropyDetection` | `true` | enable the entropy pass of secret detection |
| `entropyThreshold` | `hygiene.entropyThreshold` | `4.5` | bits/char for base64 values (hex uses this minus 1.5) |
| `validateCommits` | `hygiene.validateCommits` | `false` | enable Conventional Commits validation |
| `commitCheckCount` | `hygiene.commitCheckCount` | `20` | number of recent non-merge commits to check |
| `allowedCommitTypes` | `hygiene.allowedCommitTypes` | Conventional Commits defaults | commit types to accept, replaces the defaults |
| `profile` | `hygiene.profile` | `DEFAULT` | `DEFAULT`, `STRICT`, `RELAXED` or `SECURITY_ONLY`, see [Policy profiles](#policy-profiles) |
| `baseline` | `hygiene.baseline` | `false` | report only findings in code changed since `baselineBranch` |
| `baselineBranch` | `hygiene.baselineBranch` | `main` | branch to compare with, also for `scanCommitHistory`, `checkMigrations`, `checkExistingHelpers`, `checkHiddenClasses` and the goal [`compare`](compare.md) |
| `waiverFile` | `hygiene.waiverFile` | `hygiene-waivers.json` | file with accepted findings, see [Waivers](existing-projects.md#waivers) |
| `scanCommitHistory` | `hygiene.scanCommitHistory` | `false` | look for secrets in the commits since `baselineBranch` |
| `checkMigrations` | `hygiene.checkMigrations` | `false` | check Flyway migrations |
| `migrationPath` | `hygiene.migrationPath` | `db/migration` | directory of the migrations, found at any depth |
| `validateLicenses` | `hygiene.validateLicenses` | `false` | enable license checks |
| `allowedLicenses` | `hygiene.allowedLicenses` | | if set, any other license is a WARNING |
| `deniedLicenses` | `hygiene.deniedLicenses` | | licenses that fail the build |
| `checkVulnerabilities` | `hygiene.checkVulnerabilities` | `false` | look up dependencies on [OSV.dev](https://osv.dev) |
| `osvApiUrl` | `hygiene.osvApiUrl` | `https://api.osv.dev` | OSV endpoint, for a mirror or proxy |
| `osvTimeoutSeconds` | `hygiene.osvTimeoutSeconds` | `30` | timeout per OSV request |
| `validateSbom` | `hygiene.validateSbom` | `false` | check that the build produced an SBOM, and that it lists what is in the jar |
| `checkHiddenClasses` | `hygiene.checkHiddenClasses` | `false` | report classes in an updated library that its source jar doesn't have. Downloads the jars, see [Updated libraries](supply-chain.md#updated-libraries) |
| `recordBuild` | `hygiene.recordBuild` | `false` | record what each plugin does, and compare it with `hygiene-build.json`. Needs `<extensions>true</extensions>`, see [What the plugins do](supply-chain.md#what-the-plugins-do) |
| | `hygiene.updateBuildList` | `false` | save what this build did in `hygiene-build.json`. Only for the command line |
| `enableSpiRules` | `hygiene.enableSpiRules` | `true` | run [custom rules](custom-rules.md) found on the plugin classpath |
| `readmeCandidates` | `hygiene.readmeCandidates` | `README.md`, `README`, `README.rst`... | accepted README names, replaces the defaults |
| `licenseCandidates` | `hygiene.licenseCandidates` | `LICENSE`, `LICENSE.md`, `COPYING`... | accepted LICENSE names, replaces the defaults |
| `additionalScannedExtensions` | `hygiene.additionalScannedExtensions` | | extra extensions for the secret, merge-conflict and hidden character scans |
| `additionalSensitiveFilenames` | `hygiene.additionalSensitiveFilenames` | | extra filenames treated as sensitive |
| `additionalSensitiveExtensions` | `hygiene.additionalSensitiveExtensions` | | extra extensions treated as sensitive |
| `additionalSkipDirectories` | `hygiene.additionalSkipDirectories` | | extra directory names to skip (`target`, `.git`, `.idea`, `.mvn`, `node_modules` are always skipped, except that `.mvn` is scanned for secrets unless you list it here, and a package named `target`, for example below `src/main/java`, is scanned). A git submodule or another clone inside the project is always skipped, also when it is a module of the build |
| `additionalRequiredGitignorePatterns` | `hygiene.additionalRequiredGitignorePatterns` | | extra patterns `.gitignore` must contain |

## Policy profiles

`-Dhygiene.profile=STRICT` changes the severity of every finding at once:

| Profile | Effect |
|---------|--------|
| `DEFAULT` | severities as listed in [Rules](rules.md) |
| `STRICT` | WARNING becomes ERROR, INFO becomes WARNING |
| `RELAXED` | ERROR becomes WARNING, WARNING becomes INFO. This includes hardcoded secrets, so the build no longer fails on them |
| `SECURITY_ONLY` | keeps only `HM-SEC-*`, `HM-VLN-*`, `HM-LIC-*`, `HM-DEP-001`, `HM-DEP-006`, `HM-BLD-003`, `HM-SRC-004`, `HM-SRC-007` and `HM-AI-001` to `HM-AI-003`. Custom rules are dropped |
