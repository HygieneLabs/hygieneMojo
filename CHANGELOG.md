# Changelog

All notable changes to this project are documented here.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses [Semantic Versioning](https://semver.org/).

## [0.9.0] - 2027-01-02

### Added

- The ten list settings that could only be set in the pom (such as `allowedLicenses`, `readmeCandidates` and `additionalSkipDirectories`) can now also be set on the command line, for example `-Dhygiene.allowedLicenses=MIT,Apache-2.0`.
- `HygieneMojo` warns when a waiver names a rule that does not exist, so a typo such as `HM-SEC-01` no longer goes unnoticed (#46). Only ids that start with `HM-` are checked, because a custom rule has an id of its own, and a waiver without effect hides nothing, so the build does not fail.
- `LookAlikeLetterValidator` (`HM-SRC-007`) warns about names in Java code that mix Latin letters with Cyrillic or Greek ones that look the same, such as `isAdmin` with a Cyrillic `A`.
- With the new `githubStepSummary` setting, the findings are appended as a Markdown table to the GitHub Actions job summary, so they can be read without opening the build log. It is off by default and never changes whether the build passes.
- Each rule has a page in [docs/rules](docs/rules.md) with an example that is reported, one that isn't, the reason and the fix. The findings in GitHub Code Scanning link to it.
- The classes custom rules use (`HygieneRule`, `AbstractHygieneRule`, `FileUtils`, `Finding`, `FindingLocation`, `Severity`, `ValidationContext` and `ValidationScope`) now have Javadoc, so an IDE explains them while a rule is written (#70).
- Add a GitLab CI example that runs the check in merge request pipelines and retains both JSON and SARIF reports as artifacts, including when the check fails.
- `TestNamingValidator` (`HM-BLD-004`) reports test classes that the build never runs because of their name, such as `PaymentTest1` or an `*IT` class in a build without the Failsafe plugin. It compares the names of the class with the includes and excludes of Surefire and Failsafe, never reports an abstract class, and is off by default with `checkTestNaming`.
- `SourceSuppressionValidator` (`HM-SRC-005`) counts configured limits for `@SuppressWarnings`, `NOSONAR` comment markers and JUnit `@Disabled` annotations, including test sources. Baseline mode counts only markers on changed lines.
- `HM-BLD-001` also reports a Dockerfile whose last stage names an older Java than the pom, as a WARNING, because an application started from that image does not run (#114). An image that is no JDK, and a newer image, are left alone.
- New rule `HM-SEC-005` (`PaymentDataValidator`, off by default, turn it on with `checkPaymentData`) reports credit card numbers and IBANs in all text files of the repository, test resources included, where `HM-SEC-001` does not look. A number is reported as a WARNING only when its checksum is right. Well-known test numbers such as `4242 4242 4242 4242` are ignored, and the message never shows more than the last four characters (#179).
- The vulnerability check (`HM-VLN-001`) reports the fixed Maven dependency version when the existing OSV advisory identifies a fix for the affected package and version range.
- A GitHub Action, `HygieneLabs/hygieneMojo@v0.9.0`. It runs the checks without a change in the pom and can send the findings to GitHub Code Scanning. See [docs/ci.md](docs/ci.md#github-action).
- Each release has an SBOM in the CycloneDX format, on Maven Central and next to the jars on GitHub.
- A JSON schema for `hygiene-waivers.json`, so that editors complete the keys and mark mistakes. See [docs/existing-projects.md](docs/existing-projects.md#waivers).
- `hygiene-waivers.json` accepts a pattern such as `src/legacy/**` in `file`, so one waiver covers a folder.
- `AgentCommandsValidator` (`HM-AI-006`) reports Maven commands in `AGENTS.md` and other instruction files for AI agents that name a profile (`-P`), module (`-pl`) or test class (`-Dtest=`, `-Dit.test=`) that the project doesn't have (#291).
- The `hygiene:explain` goal lists built-in rules or prints a rule page from the plugin jar, without inspecting a project or needing a network connection.
- New rule `HM-GOV-006` (`ReadmeVersionValidator`, WARNING) reports a README that shows an older version of the project than the newest release tag in git.
- `validateSbom` also looks into the finished jar and reports libraries that the SBOM doesn't list, or lists with another version ([`HM-GOV-007`](docs/rules/HM-GOV-007.md)). If such a library is packed inside somebody else's jar, the finding is only an INFO. It reads SBOMs in the JSON format of CycloneDX.
- `checkExistingHelpers` reports new helper methods that a library of the project already has, such as an own `isBlank` next to Commons Lang ([`HM-SRC-006`](docs/rules/HM-SRC-006.md)). It knows Commons Lang, IO, Codec and Collections, Guava and Spring Core.
- New rule `HM-BLD-003` (`BuildRecorder`, off by default) records what each Maven plugin does during the build: servers, programs, files outside of `target`, and places such as `~/.ssh`. It compares that with `hygiene-build.json` and fails the build when a plugin does something new. [What the plugins do](docs/supply-chain.md#what-the-plugins-do) has the setup.
- New goal `compare`: `mvn compile hygiene:compare` tells whether the changes since `main` leave the compiled code the same, and names the classes and methods that are different. If every commit is `docs` or `style` and the code changed anyway, that is a WARNING, `HM-SCM-002`. [Compare the compiled code](docs/compare.md) explains it.
- HM-SEC-001 reports provider-specific tokens from Google, Vault, SonarQube, Grafana, Atlassian, OpenRouter, Groq, GitLab runners and New Relic as errors.
- `HM-AI-004`, `HM-AI-006` and `HM-SRC-004` also recognise the instruction files of Junie, JetBrains AI Assistant, Kiro, Amazon Q, Roo Code, Continue, Augment, GitHub Copilot agents, Qwen Code and Warp.
- Added a troubleshooting page to the documentation covering common first-run, CI, baseline, SARIF and multi-module problems, each with its symptom, cause and fix.
- HM-BLD-001 now reads the Java version from a Dockerfile `ARG` default, from distroless image names such as `gcr.io/distroless/java17-debian12`, and from Dockerfiles under `src/main/docker` such as `Dockerfile.jvm`.
- The SARIF report now carries each built-in rule page as `help.markdown` (with a short `help.text`), so GitHub code scanning shows the explanation under the finding. Links inside the page are rewritten to absolute GitHub URLs, and custom rules get no help entry (#378).
- The GitHub Actions job summary links each built-in rule to its rule page.
- `HM-SRC-005` also counts JUnit 4 `@Ignore`, TestNG `@Test(enabled = false)` and Kotlin `@Suppress`. A project that already sets a limit can therefore see a higher number after updating, because these annotations are now included in the count.
- `TodoCommentValidator` (`HM-SRC-003`) also counts TODO comments in `.kts`, `.gradle`, `.scala`, `.js`, `.sh`, `.py` and Dockerfiles (#391). A project with a limit in `todoThreshold` can get a higher number after the update. `SourceSuppressionValidator` (`HM-SRC-005`) uses the same file list for `NOSONAR` markers.

### Changed

- Every setting is now described in the plugin descriptor, so `mvn help:describe` and IDEs show what each setting does instead of a blank description.
- `HM-SEC-001` reports fully formed SendGrid, PyPI, DigitalOcean, Docker Hub, Slack incoming webhook, and Hugging Face tokens as errors.
- Hardcoded-secret scanning now reports known provider tokens (such as AWS access key IDs and GitHub tokens) found in comment lines, while password assignments, placeholders and the word "Bearer" on its own in comments remain unreported. Existing projects may therefore see new errors for tokens left in comments; rotate and remove such tokens, or use a baseline or waiver for findings that are accepted.
- The HM-DEP-004 rule page now shows both a duplicate dependency in `<dependencyManagement>` and a normal managed dependency used once in `<dependencies>` (#380).

### Fixed

- `JavaVersionConsistencyValidator` (`HM-BLD-001`) now also reports a `java.version` that differs from `maven.compiler.release`, not only from `maven.compiler.source` and `maven.compiler.target`.
- `SystemOutValidator` (`HM-SRC-002`) now also reports method references such as `System.out::println` and calls to `append` and `write` on `System.out` and `System.err`.
- `MergeConflictValidator` (`HM-SRC-001`) now checks JavaScript, TypeScript, CSS, Python, Gradle, Kotlin scripts, shell scripts, TOML and Dockerfiles for unresolved merge conflicts by default (#27).
- `ConventionalCommitValidator` (`HM-SCM-001`) no longer reports commit subjects with two scopes such as `feat(api,web): add login`, a scope such as `@acme/ui`, or git's own `Reapply "..."` subjects.
- HM-SEC-001 now reports passwords written with a quoted key, such as `"password": "hunter2hunter2"` in JSON and Python files. A value that is wholly wrapped in angle brackets, such as `<API_KEY>`, is treated as a placeholder and not reported.
- Text files that are not UTF-8, such as older ISO-8859-1 `.properties` files, are now read as ISO-8859-1 instead of being skipped, so HM-SEC-001 and HM-SRC-001 see them too. Binary files are still skipped.
- Finding messages from HM-SEC-001, HM-SEC-002, HM-BLD-002, HM-SRC-001 and HM-SRC-002 now name the file by its path from the project folder instead of the absolute path of the machine, and the large-file size is formatted independently of the machine language.
- `HardcodedSecretValidator` (`HM-SEC-001`) now finds a password inside a URL, such as `mongodb://app:...@db.internal` (#55).
- `SnapshotDependencyValidator` (`HM-DEP-001`) and `DependencyVersionPinningValidator` (`HM-DEP-002`) now also report SNAPSHOT versions and version ranges in a plugin's own dependencies, including those declared in plugin management. An entry that is only in plugin management and that nothing uses is a warning.
- `SnapshotDependencyValidator` (`HM-DEP-001`) warns about SNAPSHOT dependencies, managed dependencies and plugins in profiles that aren't active (#57).
- A certificate file (`ca.pem`, `root.cer`, `root.der`) that holds only public certificates is no longer reported as a secret; a file that also holds a private key, holds something else, or cannot be read as text is still reported (#58).
- HM-SEC-003 now also reports `.env.prod`, `.env.test` and other `.env.*` files (files that are meant to be committed, such as `.env.example`, `.env.defaults` and `.env.vault`, stay unreported), private keys and password databases ending in `.p8`, `.ppk` or `.kdbx`, and Terraform state files such as `prod.tfstate` and `prod.tfstate.backup`, not only `terraform.tfstate` (#59).
- A dependency whose license is written as a choice, such as `Apache-2.0 OR MIT`, is now checked choice by choice: it is allowed when one of them is allowed and not denied, and reported only when every choice is denied or none is allowed (`HM-LIC-002` and `HM-LIC-003`). Names with `AND`, `WITH` or brackets are left as they are (#61).
- A pattern configured in `additionalRequiredGitignorePatterns` with a leading `/`, such as `/build/`, now matches the same line in `.gitignore`, so it is no longer reported as missing (`HM-GOV-003`). The message still shows the pattern as it was configured (#62).
- `GitignoreValidator` (`HM-GOV-003`) reports modules whose `target/` isn't ignored, for example when the root `.gitignore` only has `/target/` (#63).
- `JavaVersionConsistencyValidator` (`HM-BLD-001`) reads Java versions from the Maven Compiler Plugin configuration, preferring those values to the corresponding properties and ignoring execution-specific settings.
- `ConventionalCommitValidator` (`HM-SCM-001`) only checks the commits of your branch in baseline mode. Old commits of the baseline branch are no longer reported (#66).
- The JSON report now says `"passed": false` when `failOnWarning` fails the build, because of a warning. Before, it said `"passed": true` in that case, so a script that read the report could miss the failure (#67).
- A very long value such as `a.a.a.a…` no longer ends the check of `HardcodedSecretValidator` (`HM-SEC-001`) with a `StackOverflowError` (#68).
- `HardcodedSecretValidator` (`HM-SEC-001`) also scans `.sql`, `.bat` and `.cmd` files, Makefiles and `.mk` files (#125). In SQL only a string literal counts as a value, so `u.password = l.password_hash` stays quiet, and a line that starts with `--` is a comment. In batch files `REM`, `@REM` and `::` start a comment, `set /p` asks for a value instead of setting one, and `%NAME%` and `!NAME!` read a variable. The PowerShell part of a batch file, such as the one in the Maven wrapper `mvnw.cmd`, is read as PowerShell. In a Makefile the assignments `:=` and `?=` count like `=`, and a target such as `reset-password: docker-compose-up` is skipped. SQL files are not searched for random strings (`HM-SEC-002`), because seed data is full of ids and hashes.
- `HardcodedSecretValidator` (`HM-SEC-001`) also finds a password given as a key and a value in a call, such as `Map.of("password", "hunter2")` or `props.put("client_secret", "...")` (#134). An empty value, a variable, the name of a setting, a label and a list of words such as `Set.of("password", "token")` stay unreported.
- `HardcodedSecretValidator` (`HM-SEC-001`) also finds a password in the default value of a setting in code, such as `@Value("${db.password:hunter2}")` (#134). An empty default, a default that reads another setting such as `${db.password:${DB_PASSWORD}}`, and the name of a setting stay unreported.
- `HardcodedSecretValidator` (`HM-SEC-001`) also finds a password on the command line, such as `mysql --password hunter2` or `curl -u app:hunter2` (#135). A value read from a variable, such as `--password "$DB_PASSWORD"`, and `--password-stdin` stay unreported. `-u` is only read after `curl`, because `docker run -u app:group` names a group.
- `HardcodedSecretValidator` (`HM-SEC-001`) also finds a password set with the old form `ENV NAME value` in a Dockerfile, such as `ENV DB_PASSWORD hunter2` (#135). Before, only `ENV NAME=value` was read. A reference such as `ENV DB_PASSWORD $DB_PASSWORD` stays unreported, and other files are not read this way.
- `HardcodedSecretValidator` (`HM-SEC-001`) also finds a passphrase, such as `passphrase: ...` in YAML, `keyPassphrase = "..."` or `setPassphrase("...")` (#135). A reference such as `${SSH_PASSPHRASE}` and the name of a setting such as `"ssh.passphrase"` stay unreported, and so does the name of a variable, as in `gpg-passphrase: MAVEN_GPG_PASSPHRASE` or `server-password: MAVEN_PASSWORD` in a workflow.
- The checks also scan files whose extension is in capitals, such as `App.YML` or `Main.JAVA` (#183). Before, every validator skipped them, so a secret, a merge conflict or a hidden character in such a file went unreported. Extensions in the settings, such as `additionalScannedExtensions`, match in any case too, and so does `FileUtils.hasExtension` for [custom rules](docs/custom-rules.md).
- HM-AI-001 now also sees MCP servers started through a shell (`sh -c "npx ..."`) or with `docker container run`, instead of missing their unpinned version.
- HM-AI-001 now rejects MCP server versions that can change, such as a `:main` image tag or `==1.*`, instead of accepting them as pinned.
- HM-DEP-001 now also flags timestamped SNAPSHOT dependency versions such as `1.0.0-20251225.101112-3`, not only versions ending in `-SNAPSHOT`.
- CommitHistoryValidator (HM-SEC-004) also reports sensitive files such as `server.pem`, `id_rsa`, `app.p12` and `.env` that were added in a commit and removed again.
- Git commands now find the repository from the project directory when the plugin runs in a worktree commit hook, while retaining the index selected by Git. This fixes missing findings for tracked files in project subdirectories.
- `SensitiveFileValidator` (`HM-SEC-003`) now says so when git cannot answer, for example when the folder belongs to another user in a CI container, instead of quietly falling back to `.gitignore` and missing a committed `.env` (#189). The message names `git config --global --add safe.directory <folder>`. A project that is not a repository at all stays silent, because that is normal.
- A long commit message or vulnerability summary with an emoji at the point where it is shortened no longer breaks the JSON and SARIF reports (#191).
- `PluginVersionPinningValidator` (`HM-DEP-005`) now also checks plugins declared in `<reporting>` and in `<profiles>` (`<build>` and `<reporting>`), honoring versions from `<pluginManagement>` and `<build><plugins>` in both the main build and the profile itself (#192).
- HM-AI-003 also reports `"enableAllProjectMcpServers": true` in `.claude/settings.json`, which lets the agent use every MCP server defined in the repository without asking (#194).
- The `HM-SCM-001` commit message check now reads only the normal output of `git log`. Warnings and errors git writes to stderr, such as a damaged commit-graph file, and the `gpg:` lines printed for signed commits when `log.showSignature` is set, are no longer reported as commit messages that are not conventional (#196).
- `HiddenCharacterValidator` (`HM-SRC-004`) checks Jenkinsfiles, Makefiles, `.vue` and `.css` files, `.env` and `.env.*` as code, so a character that changes the text direction is an error there, as in a Dockerfile. It also checks the names of all files: `Pay<U+200B>ment.java` next to `Payment.java` is reported, with the hidden character written as its code, and a folder is reported once (#197).
- The README and LICENSE check now ignores case in file names, so `Readme.md` or `license.txt` counts on Linux as it already did on macOS (#199). Before, the rule reported a missing README or LICENSE for those names on Linux.
- JSON files that start with a byte order mark, as some Windows editors write them, are now read as usual (`hygiene-waivers.json` and `.mcp.json`).
- Files of a git submodule or of another clone inside the project are no longer checked: a folder below the project root with its own `.git` (a file in a submodule, a folder in a clone) is skipped by every check that reads files, because its files belong to that repository and only its own `.gitignore` applies to them (#202).
- `GitignoreValidator` (`HM-GOV-003`) now treats `target/` as covering Maven's compiled `*.class` files and reports missing `*.log`, `*.iml`, `.idea/`, and `*.class` patterns as `INFO` instead of `WARNING`, leaving `WARNING` for missing `.gitignore`, `target/`, and `.env` (#204).
- `TodoCommentValidator` (`HM-SRC-003`) now only searches inside comments instead of matching identifiers, string literals, or Markdown prose, and includes file paths, line numbers, and a finding location in its report (#205).
- `MigrationValidator` (`HM-DB-002`, `HM-DB-003`) compares every migration below the same `db/migration`, so equal versions in subfolders such as `2024/` and `2025/` are found, as Flyway reads the subfolders too. Folders named after a database (`h2`, `postgresql`, `postgres`, `mssql` and the other names Spring Boot uses for `{vendor}`), folders such as `master/` and `tenant/` that already share a version on the base branch, and the `db/migration` of another module still keep their own versions. The message names each file with its subfolder (#207).
- `HardcodedSecretValidator` (`HM-SEC-001`) no longer counts a `"""` in a comment or in a normal string as the start of a text block, so a password after such a line is found again. In Groovy, Gradle, Jenkinsfiles, Python and TOML, `'''` starts a text block as well, and a password inside one is found (#209).
- `HardcodedSecretValidator` (`HM-SEC-001`) no longer treats `"""` in JavaScript, Go, Terraform, PowerShell and similar files as the start of a text block, so a password after such a line is found (#226).
- `HM-SEC-001` now scans `.scala` files by default, so a password in Scala code is found, as it already was in Kotlin (#227).
- HM-SEC-002 no longer flags web address paths, slash-separated paths made of ordinary words, or trailing comments behind code as high-entropy secrets. Real secrets containing `/` or appearing in URL query strings are still reported. (#231)
- `SystemOutValidator` (`HM-SRC-002`) no longer reports console calls inside block comments.
- HM-SRC-004 no longer fails the build when the same variation selector is repeated three or more times. It is now a warning, and silent in bundled scripts. Rare selectors are still errors.
- `JavaVersionConsistencyValidator` (`HM-BLD-001`) no longer reports a missing Java version when it is set only in a compiler plugin execution or in plugin management. These declarations do not add mismatch warnings.
- In baseline mode, the modules of a build share one comparison with `baselineBranch` (#326). Before, each module asked git again, which took long in a large repository.
- HM-SRC-004 and HM-SRC-007 now also check files that contain a broken byte: one wrong byte no longer hides hidden characters or look-alike letters in the rest of the file, and agent instruction files are read even when they contain a zero byte (#353).
- HM-SEC-003 and HM-SEC-004 accept text certificate files that contain only certificates or public keys, including RSA public keys.
- HM-GOV-006 now counts `artifactId-1.2.0` release tags (the maven-release-plugin default) when the prefix is the project's own `artifactId`, so a README showing an older version is reported. Another project's prefixed tag is still ignored (#370).
- HM-SRC-001 scans additional source, template, configuration and documentation files for unresolved merge conflicts, including JSX, TSX, Go, Jenkinsfile and CODEOWNERS.
- The GitHub job summary now reports the real number of errors and warnings, also when more than 100 findings are listed.
- HM-DEP-003 checks the scope of WireMock, ArchUnit, Spock, MockK, MockWebServer, Reactor Test, Spring test libraries and the Maven plugin testing harness.
- `CommitHistoryValidator` (`HM-SEC-004`) reports a private key that replaced a certificate in the same file, and a private key in a file that now holds only a public certificate.
- `LicenseComplianceValidator` (`HM-LIC-003`) now recognises six more license names, including `The MIT License (MIT)` and `The PostgreSQL License`, even when the dependency POM omits the license URL (#383).
- `HM-GOV-004` now looks for the SBOM in the build directory Maven reports, so a pom that sets `<directory>out</directory>` is found, and it also finds the SPDX plugin file under `site` (`*.spdx.json`). The SBOM content comparison skips SPDX files instead of reporting them as unreadable (#385).
- `JavaVersionConsistencyValidator` (`HM-BLD-001`) reads the Java version from image names such as `ubi9/openjdk-17-runtime:1.20` instead of reporting Java 1 from the tag.
- Hidden-character scanning (HM-SRC-004) now also covers mvnw, gradlew, git hooks in .husky and .githooks, Containerfile, CODEOWNERS, and .rb, .php, .rs, .c, .cs, .mjs and .proto files (#389).
- Baseline mode reports Java version mismatches in the Dockerfile and missing patterns in `.gitignore` when only the project's pom or a parent pom changed.
- HM-SRC-002 now also reports `IO.print`/`IO.println`, statically imported `out`/`err` and `IO` print methods, `printStackTrace(System.out)`/`System.err`, and console calls split over two lines.
- HM-SEC-003 now also reports `.jceks`, `.bks` and `.bcfks` keystores, `secring.gpg`, `.dockercfg`, `.dockerconfigjson`, `.docker/config.json`, `.kube/config`, `.aws/credentials`, Maven `settings-security.xml`, and FIDO SSH keys such as `id_ed25519_sk`. A plain `config.json`, `config` or `credentials` file elsewhere is still not reported.

## [0.8.0] - 2026-12-24

### Changed

- **The groupId is now `io.github.hygienelabs`**, it was `io.github.abhinandanjoshii`. Change it in your pom. Maven forwards the old one for 0.8.0 and shows a warning, later versions are published only under the new one. The settings and the rule IDs stay the same. The Java package changed too, so [custom rules](docs/custom-rules.md#rules-built-before-080) have to be built again. The log names every rule that still uses the old one.
- A module without findings prints one line, `HygieneMojo: all checks passed`, instead of the report banner. The report-file paths are logged at debug level in that case.
- Vulnerabilities that only have a CVSS 3.x vector of 7.0 or more can now fail a build that passed before.
- The repository moved to [HygieneLabs/hygieneMojo](https://github.com/HygieneLabs/hygieneMojo). The links in the SARIF report and in the published pom point there.

### Fixed

- `HardcodedSecretValidator` (`HM-SEC-001`) finds an AWS secret access key assigned to `aws_secret_access_key`, `AWS_SECRET_ACCESS_KEY`, `aws-secret-access-key` or `secretAccessKey` (#123). Before, it was only a high-entropy warning (`HM-SEC-002`), and nothing with `entropyDetection` off.
- `HardcodedSecretValidator` (`HM-SEC-001`) finds passwords and keys with a `$` inside, such as `Pa$$w0rd123` (#124). Before, the value ended at the `$` and was too short to count. A value that starts with `$`, `${...}` and `$(...)` are still not reported. Where `$NAME` reads a variable (shell and PowerShell scripts, Dockerfiles, compose files, `.env`, GitHub workflows, `.gitlab-ci.yml`, Jenkinsfiles, Kotlin and Groovy), and for a name in capitals in any other file, `ci$GITHUB_RUN_ID` is not reported either, but `hunter2hunter2$X` still is, because the part before the `$` is long enough on its own.
- `HardcodedSecretValidator` (`HM-SEC-001`) also scans `.tsx`, `.jsx`, `.mjs`, `.cjs`, `.vue`, `.groovy` and `.ps1` files and Jenkinsfiles. In all of them only string literals count, as in other code. Scripts for the browser are not searched for random strings (`HM-SEC-002`), like `.js` and `.ts` before.
- A package named `target`, such as `com/acme/target` below `src/main/java`, is checked like any other folder (#126). Before, every folder named `target` was skipped. Build folders are still skipped, also inside `src`.
- A build in which no project runs the repository-wide checks logs a warning instead of only "All hygiene checks passed" (#127). That happens with `-pl` or `-rf` when the project Maven was started from is left out, and when that project doesn't use the plugin. A normal build with modules gets no warning.
- `VulnerabilityCheckValidator` (`HM-VLN-001`) asks OSV for the details of a vulnerability up to three times when it answers 429 or 5xx, and waits as long as `Retry-After` says, at most 30 seconds at a time and one minute for the whole check. Before, a busy OSV made a critical vulnerability a warning without any rating. If the details still can't be loaded, the message says so instead of `UNKNOWN`.
- On Windows, a path to a file on another drive no longer makes the version checks crash (`ValidatorFileUtils.relativePath`).
- A finding about something declared in a parent pom from the local Maven repository points at the `<parent>` that names it. Before, the JSON report had a path with `../` and the SARIF report an absolute path of the machine, which GitHub can't show. A parent pom that is part of the repository is still the position, as before.
- `VulnerabilityCheckValidator` (`HM-VLN-001`) rates a vulnerability that only has a CVSS 3.x vector by its score, so a critical one is an ERROR instead of an UNKNOWN warning. When the database gives its own word, that word still wins, and a malware report (`MAL-`) is always MALICIOUS. CVSS 4 vectors are not scored and stay UNKNOWN (#131).
- `PluginVersionPinningValidator` (`HM-DEP-005`) no longer reports a plugin whose version a parent pom sets in its own `<plugins>` (#133). A version that only Maven picked, because no pom has one, is still reported.
- `HardcodedSecretValidator` (`HM-SEC-001`) finds a password passed straight to a setter or builder, such as `setPassword("...")`, `.password("...")`, `withPassword("...")` and `set_password("...")` (#134). Only the password keys count here. A variable, a setting name such as `setPassword("db.password")`, a field name or label such as `setPassword("Kennwort")`, a constructor and calls with more than one argument are still skipped.
- `HardcodedSecretValidator` (`HM-SEC-001`) finds a password under a key that ends in `pass` after a word that names what it is for, such as `db.pass`, `DB_PASS`, `dbPass`, `MYSQL_PASS` or `smtp_pass` (#135). `pass` alone usually means "passed", as in `result.pass=passed` or `{"pass": "success"}`, and stays quiet, as do `bypass`, `compass` and `pass-through`.
- `VulnerabilityCheckValidator` (`HM-VLN-001`) asks OSV once per build for the same dependencies (#137). Before, every module of a multi-module build asked again for what the others had just asked for. With `mvn -T`, a module waits for an answer that another module is already getting. A failed request is not kept, and neither is an answer where the details of a vulnerability could not be loaded, so the next module asks again.
- `AgentConfigValidator` (`HM-AI-001`) no longer prints the password of a mistyped MCP server address such as `user:password@https://example.com`.
- When git isn't available, a `.gitignore` pattern with many `*` no longer makes the build hang. Patterns such as `a**b`, or with an emoji, now match the same files as in git.

## [0.7.3] - 2026-12-24

### Added

- The jars of a release can be [checked](RELEASING.md#check-a-release). The build is reproducible, and the release workflow signs which commit they come from.

### Security

- `AgentConfigValidator` (`HM-AI-001`) still printed the password of an address without `://`, such as `https:user:password@host/tool.tgz` or `github:user:password@owner/repo`. npm and uv accept some of these forms. If your MCP configuration has such an address, replace the password.

## [0.7.2] - 2026-12-24

### Fixed

- `DependencyVersionPinningValidator` (`HM-DEP-003`) also finds `spring-boot-starter-test`, Testcontainers, REST Assured and Awaitility outside the `test` scope. H2 with the scope `runtime` is no longer reported.
- `FileExistenceValidator` (`HM-GOV-001`) accepts `README.adoc`.
- `SarifReportWriter` links every rule to the README section [What it checks](README.md#what-it-checks). The old link led to a section that doesn't exist.

### Security

- `AgentConfigValidator` (`HM-AI-001`) printed the whole address of an MCP server's package into the log and the reports, with a password if the address had one. It only prints the host now. If your MCP configuration has such an address, replace the password, because old build logs and reports can still show it.

## [0.7.1] - 2026-12-24

### Changed

- Passwords in JSON files can fail a build that passed with 0.7.0. Use [baseline mode](README.md#adopting-it-on-an-existing-project) or a waiver if you can't fix them right away.

### Fixed

- Symbolic links are no longer followed. A link to a parent directory could keep the build running forever, a link to a device such as `/dev/zero` used up its memory, and files outside the project were scanned.
- `HardcodedSecretValidator` (`HM-SEC-001`) finds passwords and other credentials in JSON files, such as `"password": "x"`, where the key's closing quote sits between the key and the colon.
- `HardcodedSecretValidator` took labels in other languages for passwords, such as `password: 'Contraseña'` in a JavaScript file.

## [0.7.0] - 2026-12-23

### Added

- **HiddenCharacterValidator** (`HM-SRC-004`): characters that a reviewer can't see but a compiler or an AI agent reads, such as changed text direction (Trojan Source), text disguised as emoji parts and zero-width spaces.
- **AgentConfigValidator** (`HM-AI-001` to `HM-AI-004`): MCP servers without a fixed version, credentials in the MCP configuration, AI agents that may run any shell command, and paths of one developer's machine.
- **CommitHistoryValidator** (`HM-SEC-004`): opt-in search for secrets that one commit of the branch added and a later one removed (`scanCommitHistory`).
- **MigrationValidator** (`HM-DB-001`, `HM-DB-002`, `HM-DB-003`): opt-in check for Flyway migrations that were edited after they were merged, have the same version or are out of order (`checkMigrations`, `migrationPath`).
- **Waivers**: accept a finding with a reason and an end date in `hygiene-waivers.json` (`waiverFile`).
- `HardcodedSecretValidator` recognizes tokens of GitHub, GitLab, Slack, Stripe, npm and AI providers, temporary AWS keys, and DSA, encrypted and PGP private keys. It also scans Kotlin, Python, JavaScript, TypeScript, Go, Terraform and TOML files, `.env.*` and `.npmrc`.
- `SensitiveFileValidator` recognizes SSH keys, `.netrc`, `.git-credentials`, `.pypirc`, `.pgpass`, `.htpasswd`, `kubeconfig` and Terraform state.
- `SnapshotDependencyValidator` and `DependencyVersionPinningValidator` also check parents, plugins, build extensions and dependency management, and report `LATEST` and `RELEASE`.

### Changed

- These checks can find problems in a build that passed with 0.6.0. Use [baseline mode](README.md#adopting-it-on-an-existing-project) or a waiver if you can't fix them right away.
- Baseline mode compares secrets, conflict markers, console output and hidden characters by line. Editing a file no longer brings up everything in it.
- In a multi-module build, `target/hygiene-report.sarif` of the root module has the findings of all modules. If you upload the files of the modules too, stop doing that, or the findings appear twice.
- Malicious packages found by `VulnerabilityCheckValidator` are ERROR instead of WARNING.

### Fixed

- `HardcodedSecretValidator` skipped a line with a real secret when a word such as `example` was anywhere on it.
- `HardcodedSecretValidator` failed the build because of a `.env` that git ignores.
- `SensitiveFileValidator` missed files with upper-case names such as `PROD.PEM`.
- `GitignoreValidator` reported patterns as missing that were there in another form, such as `.env*` for `.env`.
- `SbomExistenceValidator` looked at only one SBOM, so an old valid one hid a new broken one.

## [0.6.0] - 2026-12-23

### Added

- **Custom rules**: implement `spi.HygieneRule`, register it with `ServiceLoader` and add the jar to the plugin's `<dependencies>` (`enableSpiRules`, on by default).
- **LicenseComplianceValidator** (`HM-LIC-001`, `HM-LIC-002`, `HM-LIC-003`): opt-in license checks for direct dependencies with allowed and denied lists (`validateLicenses`, `allowedLicenses`, `deniedLicenses`).
- **VulnerabilityCheckValidator** (`HM-VLN-001`, `HM-VLN-002`): opt-in lookup of direct dependencies on OSV.dev (`checkVulnerabilities`, `osvApiUrl`, `osvTimeoutSeconds`). An unreachable API never fails the build.
- **SbomExistenceValidator** (`HM-GOV-004`, `HM-GOV-005`): opt-in check that the build produced an SBOM that lists components (`validateSbom`).
- **Baseline mode**: report only findings in files changed since a branch (`baseline`, `baselineBranch`).
- **Policy profiles**: `STRICT`, `RELAXED` and `SECURITY_ONLY` adjust all severities with one property (`profile`).
- **Rules can be turned off** one by one by ID, custom rules included (`disabledRules`).
- `HardcodedSecretValidator` also scans Dockerfiles, `.sh` files and `.mvn`.

### Changed

- `SystemOutValidator` and `TodoCommentValidator` are now opt-in (`checkSystemOut`, `checkTodos`). Set `checkTodos` if you use `todoThreshold`.

### Fixed

- `SnapshotDependencyValidator` reported modules of the same build, which failed every multi-module project with a SNAPSHOT version.
- `HardcodedSecretValidator` reported ordinary code such as `String token = parseToken(input)`, constants that hold the name of a setting, code that mentions a PEM header, and Ant `<replace token="...">`.
- `HardcodedSecretValidator` reported pinned GitHub Actions, image digests and checksums as high-entropy strings.
- `SensitiveFileValidator` missed files that were committed before they were added to `.gitignore`, reported files in ignored directories, and reported test certificates in `src/test`.
- Commit validation could hang the build if `git` never finished. It now gives up after 30 seconds.
- Invalid configuration values are reported as a configuration error instead of an internal plugin failure.

## [0.5.0] - 2026-12-17

### Added

- **SARIF 2.1.0 report** at `target/hygiene-report.sarif`, ready for GitHub Code Scanning (`generateSarif`, on by default).
- **Rule IDs** (`HM-GOV-001` ... `HM-SCM-001`) on every finding, in the console output and in both reports.
- **File and line locations** on findings, including pom line numbers for dependency and plugin findings.
- **DuplicateDependencyValidator** (`HM-DEP-004`): the same dependency declared twice in `<dependencies>` or `<dependencyManagement>`.
- **PluginVersionPinningValidator** (`HM-DEP-005`): build plugins without a version. INFO when Maven supplies the version, WARNING otherwise.
- **ConventionalCommitValidator** (`HM-SCM-001`): opt-in check of recent commit subjects (`validateCommits`, `commitCheckCount`, `allowedCommitTypes`).
- **Entropy-based secret detection** (`HM-SEC-002`): high-entropy assigned values are reported as WARNING (`entropyDetection`, `entropyThreshold`).
- **Multi-module support**: repository-wide checks run once at the reactor root, and model checks run per module.
- `hygiene:check` now binds to the `validate` phase by default.
- Unit test suite (JUnit Jupiter, AssertJ), integration tests with `maven-invoker-plugin`, JaCoCo coverage.
- GitHub Actions CI on JDK 17 and 21, including a self-check of this repository with the freshly built plugin.

### Changed

- Minimum Java version is now **17** (was 21).
- The JSON report includes `ruleId` and `location` for each finding.
- Duplicate and plugin-version checks read the raw `pom.xml`, because Maven's effective model already hides both problems.
- TODO markers are matched as whole uppercase words.
- GPG signing, javadoc/source jars and Central publishing moved into a `release` profile, so `mvn verify` works without a signing key.

### Fixed

- `TodoCommentValidator` grouped every file under the project root path instead of its package.
- `TodoCommentValidator` counted `BUG` inside `DEBUG` and `XXX` inside words like `xxxl`.
- `SystemOutValidator` reported `println`/`printf` calls twice and matched call names inside string literals.
- `MergeConflictValidator` treated Markdown heading underlines and long `====` separator lines as conflict markers.
- `DependencyVersionPinningValidator` never matched `spring-boot-test`, because the entry was compared against the groupId alone.
- Double-encoded em dashes and box-drawing characters in console output.
- Test-source directories inside modules (`module/src/test`) are now skipped when scanning from the reactor root.

## [0.4.0] - not published to Maven Central

- `SystemOutValidator` and `TodoCommentValidator`.
- `JavaVersionConsistencyValidator` and `DependencyVersionPinningValidator`.
- JSON report at `target/hygiene-report.json`.
