# HM-VLN-001: Known vulnerability

**Severity:** ERROR / WARNING · **Default:** off, turn it on with `-Dhygiene.checkVulnerabilities=true` · **Validator:** `VulnerabilityCheckValidator`

[OSV.dev](https://osv.dev) knows a vulnerability in a direct dependency, or the package is known to be malicious. ERROR for critical, high and malicious, WARNING for the rest.

## Why it matters

Attackers read the same database.

## Reported

`pom.xml`:

```xml
<dependencies>
    <dependency>
        <groupId>org.apache.logging.log4j</groupId>
        <artifactId>log4j-core</artifactId>
        <version>2.14.1</version>
    </dependency>
</dependencies>
```

## Not reported

`pom.xml`:

```xml
<dependencies>
    <dependency>
        <groupId>org.apache.logging.log4j</groupId>
        <artifactId>log4j-core</artifactId>
        <version>2.26.1</version>
    </dependency>
</dependencies>
```

## How to fix it

Update the dependency. The finding includes a fixed version when the OSV advisory names one for the installed Maven package and affected version range. This is a fix for this advisory, not a claim that the new version has no other vulnerabilities. If no fixed version is known, the finding still has the ID of the vulnerability; see its page on OSV.dev. If there is none yet, or the problem doesn't concern you, add a [waiver](../existing-projects.md#waivers) with the reason and a date.

## Good to know

The check sends the names and versions of your dependencies to OSV.dev, nothing else. [Supply chain checks](../supply-chain.md) has the details.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-VLN-001"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-VLN-001` or `<disabledRules>` in the [pom](../configuration.md).
