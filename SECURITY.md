# Security policy

## Supported versions

Only the [latest release](https://github.com/HygieneLabs/hygieneMojo/releases/latest) gets security fixes.

## Reporting a vulnerability

Please **do not open a public issue**. Report the problem through [GitHub's private vulnerability reporting](https://github.com/HygieneLabs/hygieneMojo/security/advisories/new) (**Security → Report a vulnerability**) and include:

- the plugin version;
- what an attacker could do;
- the steps or a small project that shows the problem.

## What counts

Examples of security problems in HygieneMojo:

- a secret value that ends up in the log or in a report;
- a scanned repository that makes the plugin run code or write outside `target/`.

A credential the plugin misses, or reports by mistake, is a normal bug. [Open an issue](https://github.com/HygieneLabs/hygieneMojo/issues/new/choose) for it, without the real credential.

## Verifying a release

Every release on Maven Central is signed with the GPG key in [publickey.asc](publickey.asc) (fingerprint `54540F3FD0094D1D06953BFAAFA76CB2B5659B6B`).

Download the `.jar` and its matching `.jar.asc` signature from the release folder on Maven Central, for example [version 0.7.1](https://repo1.maven.org/maven2/io/github/abhinandanjoshii/hygiene-maven-plugin/0.7.1/), then import the key and verify the archive:

```bash
gpg --import publickey.asc
gpg --verify hygiene-maven-plugin-0.7.1.jar.asc hygiene-maven-plugin-0.7.1.jar
```

A valid signature prints `Good signature from "Abhinandan Joshi <abhinandanjoshi2005@gmail.com>"` and `Primary key fingerprint: 5454 0F3F D009 4D1D 0695  3BFA AFA7 6CB2 B565 9B6B` (compare the fingerprint with the one above).

`gpg` will also print `WARNING: This key is not certified with a trusted signature!` unless you have locally signed or marked the key as trusted in your keyring. That warning only reflects your local GPG trust database; as long as `gpg` reports `Good signature` and the primary key fingerprint matches, the signature is valid.

