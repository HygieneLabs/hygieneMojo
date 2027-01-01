# HM-GOV-004: No SBOM

**Severity:** WARNING · **Default:** off, turn it on with `-Dhygiene.validateSbom=true` · **Validator:** `SbomExistenceValidator`

The build output has no SBOM, the list of all components in your software. The rule looks for `bom.json`, `bom.xml`, `sbom.json` and `sbom.xml` in the build directory (`target` by default, or the directory configured with `<directory>` in the pom), and in `classes/META-INF/sbom` and `site` inside it. It also finds the `*.spdx.json` files of the SPDX Maven plugin.

## Why it matters

When the next big vulnerability is published, the SBOM answers in seconds whether you ship the library. Some customers and laws ask for one.

## Reported

A build that writes no SBOM.

## Not reported

`target/bom.json`:

```json
{
  "bomFormat": "CycloneDX",
  "specVersion": "1.6",
  "components": [
    { "type": "library", "group": "org.slf4j", "name": "slf4j-api", "version": "2.0.16" }
  ]
}
```

## How to fix it

Create one with the [CycloneDX plugin](https://github.com/CycloneDX/cyclonedx-maven-plugin), and run this check in a later phase, see [Supply chain checks](../supply-chain.md).

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-GOV-004"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-GOV-004` or `<disabledRules>` in the [pom](../configuration.md).
