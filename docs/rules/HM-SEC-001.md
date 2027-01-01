# HM-SEC-001: Hardcoded secret

**Severity:** ERROR · **Default:** on · **Validator:** `HardcodedSecretValidator`

A password, key or token in a file of the repository: tokens of AWS, GitHub, GitLab, SendGrid, PyPI, DigitalOcean, Docker Hub, Slack, Stripe, npm and AI providers including Hugging Face, private keys, and values that are assigned to a name such as `password` or `api_key`. The report has the file and the line, never the value.

The rule also recognizes Google API keys and OAuth client secrets, Vault service tokens, SonarQube tokens, Grafana service account tokens, Atlassian API tokens, OpenRouter and Groq API keys, GitLab runner tokens and New Relic user keys.

## Why it matters

Everybody who can read the repository can use it, and so can every tool that has a copy: CI, backups, forks. Deleting the line doesn't help, because the old commit still has it.

## Reported

`src/main/resources/application.yml`:

```yaml
spring:
  datasource:
    username: shop
    password: hunter2hunter2
```

### In a Compose file

`docker-compose.yml`:

```yaml
services:
  db:
    image: postgres:16
    environment:
      POSTGRES_PASSWORD: hunter2hunter2
```

### In an XML file

`ci/settings.xml`:

```xml
<server>
  <id>nexus</id>
  <username>deploy</username>
  <password>hunter2hunter2</password>
</server>
```

`src/main/resources/persistence.xml`:

```xml
<property name="hibernate.connection.password" value="hunter2hunter2"/>
```

## Not reported

`src/main/resources/application.yml`:

```yaml
spring:
  datasource:
    username: shop
    password: ${DB_PASSWORD}
```

### In a Compose file

`docker-compose.yml`:

```yaml
services:
  db:
    image: postgres:16
    environment:
      POSTGRES_PASSWORD: ${POSTGRES_PASSWORD}
```

### In an XML file

`ci/settings.xml`:

```xml
<server>
  <id>nexus</id>
  <username>deploy</username>
  <password>${env.NEXUS_PASSWORD}</password>
</server>
```

## How to fix it

1. Replace the credential where it is used. It has to be treated as public.
2. Read the new one from the environment or from a secret store.
3. Don't rewrite the history only because of this. The old value is useless once it is replaced.

## Good to know

Test code, placeholders such as `changeme` and files that Git ignores are not reported. [How the checks decide](../rules.md#how-the-checks-decide) has the details.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-SEC-001"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-SEC-001` or `<disabledRules>` in the [pom](../configuration.md).
