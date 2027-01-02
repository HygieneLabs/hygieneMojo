# Releasing

This page is for maintainers. Users get new versions from Maven Central, so nothing reaches them before a release, also when it is already on `main`.

![Merge the new version, start the release workflow, and approve it. Then it publishes to Maven Central, creates the tag and the GitHub release, and tells the contributors](docs/images/release.svg)

## Make a release

A bot opens the issue "Time for a release" when changes wait for a week or a milestone is done. It shows the text for the release, and the steps are these:

1. Open a pull request that sets the new version in `pom.xml`, [README.md](README.md), [docs/index.md](docs/index.md), [docs/custom-rules.md](docs/custom-rules.md), [docs/ci.md](docs/ci.md), [docs/rules.md](docs/rules.md), [docs/supply-chain.md](docs/supply-chain.md), [CONTRIBUTING.md](CONTRIBUTING.md), [action.yml](action.yml) and the issue forms. Run `python3 .github/scripts/changelog.py release X.Y.Z`, which moves the entries from [changelog.d](changelog.d/README.md) to [CHANGELOG.md](CHANGELOG.md). Set `project.build.outputTimestamp` in `pom.xml` to the date it wrote there. Merge it.
2. Optional: start the workflow **Real projects** on `main`. It compares the findings with the last release.
3. When CI on `main` is green, open **Actions → Release → Run workflow** and enter the version.
4. Approve the job **Publish to Maven Central**. This can't be undone, a published version can't be changed or deleted.

The tag and the GitHub release are created after Maven Central has the version. The text comes from the changelog, and GitHub adds the merged pull requests and new contributors. The jars, the SBOM, their signatures and the proof of origin are attached to it.

At the end, the helper bot tells everybody whose work is in the release, with one comment per person. Who reported a bug that somebody else fixed gets a comment on the issue. To see the comments before, run `GH_REPO=<owner>/<repo> python3 .github/scripts/release-thanks.py X.Y.Z --dry-run` after the tag exists, or for an older version.

### By hand

```bash
./mvnw clean deploy -P release
git tag -a vX.Y.Z -m vX.Y.Z
git push origin vX.Y.Z
```

This needs the signing key and a `central` server in `~/.m2/settings.xml`. The pushed tag creates the GitHub release. A release made by hand has no proof of origin and no files on GitHub.

## Check a release

Anybody can check where a jar comes from:

- **Proof of origin.** The workflow signs which commit and which workflow run built the jars. This works for versions after 0.7.2 that were released by the workflow:

  ```bash
  gh attestation verify hygiene-maven-plugin-X.Y.Z.jar --repo HygieneLabs/hygieneMojo
  ```

  The proof is also a file of the GitHub release. With `--bundle hygiene-maven-plugin-X.Y.Z.intoto.jsonl`, the command uses this file instead of asking GitHub for it.

  Version 0.7.3 was released before the repository moved to HygieneLabs. Its proof names the old address, and only the file has it:

  ```bash
  gh attestation verify hygiene-maven-plugin-0.7.3.jar --repo abhinandanjoshii/hygieneMojo \
    --bundle hygiene-maven-plugin-0.7.3.intoto.jsonl
  ```

- **SBOM.** Versions after 0.8.0 have a list of all components in the [CycloneDX](https://cyclonedx.org) format, `hygiene-maven-plugin-X.Y.Z-cyclonedx.json`, on Maven Central and in the GitHub release. The plugin has no dependencies of its own, so everything in it comes from Maven. The scope there is `provided`. The proof of origin covers this file too.

- **Reproducible build.** Versions after 0.7.2 can be built again from their tag, and the jars are the same byte for byte. After 0.8.0, so is the SBOM. Use the Java version of the [workflow](.github/workflows/release.yml). The javadoc jar is only the same with exactly the same update of Java, for example 21.0.13:

  ```bash
  git checkout vX.Y.Z
  ./mvnw -P release clean package -DskipTests
  shasum -a 256 target/*.jar target/*-cyclonedx.json
  ```

  CI builds the files twice for each pull request and compares them.

## Set it up once

The workflow needs a [user token](https://central.sonatype.org/publish/generate-portal-token/) of Maven Central and the signing key. They belong in the environment `maven-central`, which only runs on `main` and after an approval:

```bash
gh secret set MAVEN_CENTRAL_USERNAME --env maven-central
gh secret set MAVEN_CENTRAL_PASSWORD --env maven-central
gh secret set MAVEN_GPG_PASSPHRASE --env maven-central
gpg --armor --export-secret-keys <key id> | gh secret set MAVEN_GPG_KEY --env maven-central
```

Store the values as they are. GitHub hides a secret in the log only in the form it was saved in, so a decoded or shortened copy would be readable.

## Website

The workflow **Website** publishes the pages in `docs` after each merge to `main`. This is off by default. To turn it on:

1. Open **Settings → Pages** and choose **GitHub Actions** as the source.
2. Run `gh variable set PUBLISH_WEBSITE --body true`.
3. Start the workflow once: **Actions → Website → Run workflow**.

Before it builds the pages, `.github/scripts/contributors.py` fills the contributors page and draws the picture for the README and the badges, so they are new after each merge. The maintainers on it are the people in `.github/CODEOWNERS`.

The text is in `docs`. The start page, the footer and the look are in `website`. To see it while you work, run `uvx zensical serve`.

It uses [Zensical](https://zensical.org), which reads `mkdocs.yml`. `.github/docs-requirements.txt` has the exact versions of all tools. After a change in `docs-requirements.in`, create it again:

```bash
uv pip compile --generate-hashes --universal --python-version 3.12 --no-header .github/docs-requirements.in -o .github/docs-requirements.txt
```

## Snapshots

Each change on `main` can be published as a `-SNAPSHOT`, so that people can try a fix before the release. This is off by default. To turn it on:

1. Enable snapshots for the namespace on [central.sonatype.com](https://central.sonatype.com/publishing/namespaces).
2. Set `MAVEN_CENTRAL_USERNAME` and `MAVEN_CENTRAL_PASSWORD` in the environment `maven-snapshots`, with a token of its own.
3. Run `gh variable set PUBLISH_SNAPSHOTS --body true`.

Maven Central deletes snapshots after some time, currently 90 days.
