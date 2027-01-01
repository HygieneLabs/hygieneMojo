# HM-GOV-007: SBOM doesn't match the jar

**Severity:** WARNING / INFO · **Default:** off, turn it on with `-Dhygiene.validateSbom=true` · **Validator:** `SbomContentValidator`

The finished jar contains a library that the SBOM doesn't list, or lists with another version. It is only an INFO when the library is packed inside somebody else's jar, because you can't change that. You also get an INFO when the two could not be compared.

## Why it matters

The SBOM is made from the list of dependencies, not from the jar. The two differ when a library is packed into another one, or when a plugin changes the jar afterwards. A scanner that reads the SBOM then says "not affected", although the vulnerable library is shipped.

## Reported

`target/bom.json` of an application that uses Netty:

```json
{
  "bomFormat": "CycloneDX",
  "specVersion": "1.6",
  "components": [
    { "type": "library", "group": "io.netty", "name": "netty-common", "version": "4.1.121.Final" }
  ]
}
```

Netty brings a copy of JCTools in its own jar, so the application ships it too. This is an INFO:

```text
app.jar contains org.jctools:jctools-core 4.0.5 (inside BOOT-INF/lib/netty-common-4.1.121.Final.jar), but target/bom.json doesn't list it
```

## Not reported

The same application with an SBOM that has both:

```json
{
  "bomFormat": "CycloneDX",
  "specVersion": "1.6",
  "components": [
    { "type": "library", "group": "io.netty", "name": "netty-common", "version": "4.1.121.Final" },
    { "type": "library", "group": "org.jctools", "name": "jctools-core", "version": "4.0.5" }
  ]
}
```

## How to fix it

- If your own build packs the library into the jar, create the SBOM from the same dependencies. With the Shade plugin, look for a `<dependency>` or an `<artifactSet>` that only one of the two plugins sees.
- If the version differs, an older copy probably sits inside another library. Update that library.
- If a library of somebody else brings it along, as in the example, you can't change the jar. Add the component to your SBOM, or accept the finding and keep in mind that scanners don't see it.

## Good to know

- The check needs the finished jar, so run it in the phase `verify`, see [Supply chain checks](../supply-chain.md#limits-and-the-right-phase). Without a jar it reports nothing.
- It recognizes a library by the `pom.properties` that Maven writes into each jar. Libraries built with Gradle often have none, and some builds remove it. So no finding doesn't prove that the SBOM is complete.
- Only SBOMs in the JSON format of CycloneDX are compared. For others you get the INFO, and the `*.spdx.json` files of the SPDX Maven plugin are skipped.
- It is about what is missing in the SBOM. A library that is listed but not in the jar is not reported.
- Each module is compared with the SBOM in its own build directory, `target` by default.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-GOV-007"` and the library in `match`, for example `"match": "org.jctools:jctools-core"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-GOV-007` or `<disabledRules>` in the [pom](../configuration.md).
