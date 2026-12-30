# HM-SEC-003: Sensitive file

**Severity:** ERROR · **Default:** on · **Validator:** `SensitiveFileValidator`

A file that usually holds credentials is committed, or it is in the project and `.gitignore` doesn't cover it: `.env` and `.env.*`, SSH keys, keystores, `*.pem`, `*.p8`, `*.ppk`, `*.kdbx`, `credentials.json`, `*.tfstate` and similar ones.

Keystores such as `app.jceks`, `app.bks` and `app.bcfks`, `secring.gpg`, `.dockercfg`, `.dockerconfigjson`, `.docker/config.json`, `.kube/config`, `.aws/credentials`, Maven `settings-security.xml`, and FIDO SSH keys such as `id_ed25519_sk` are reported too. A plain `config.json`, `config` or `credentials` file elsewhere is not.

## Why it matters

One `git add .` is enough to publish it.

## Reported

`.env`:

```properties
DB_HOST=db.internal
DB_USER=shop
```

## Not reported

`.env`:

```properties
DB_HOST=db.internal
DB_USER=shop
```

`.gitignore`:

```gitignore
.env
```

## How to fix it

Add the file to `.gitignore`. If it is committed already, `.gitignore` has no effect: run `git rm --cached .env`, commit, and replace the credentials in it. Commit a `.env.example` without values, so that others know what they need.

## Good to know

These files are meant to be committed and aren't reported: `.env.example`, `.env.sample`, `.env.template`, `.env.dist`, `.env.defaults`, `.env.schema` and the encrypted `.env.vault`.

Files below `src/test` are fine, because tests need certificates and keys. `additionalSensitiveFilenames` and `additionalSensitiveExtensions` add your own.

A `.pem`, `.cer` or `.der` file in text form that holds only public certificates isn't reported either: a certificate is public, only the private key is a secret. The file is still reported when it is binary, or when it holds a private key or anything besides base64 between the certificate markers, and a name you list in `additionalSensitiveFilenames` is always reported.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-SEC-003"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-SEC-003` or `<disabledRules>` in the [pom](../configuration.md).
