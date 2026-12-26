# Supply chain checks

All three checks are off by default.

## Licenses

```xml
<configuration>
    <validateLicenses>true</validateLicenses>
    <allowedLicenses>
        <license>Apache-2.0</license>
        <license>MIT</license>
    </allowedLicenses>
    <deniedLicenses>
        <license>GPL-3.0-only</license>
        <license>AGPL-3.0-only</license>
    </deniedLicenses>
</configuration>
```

- Use [SPDX IDs](https://spdx.org/licenses/). Common POM spellings such as "The Apache Software License, Version 2.0" are recognized. For anything else, list the name exactly as the POM declares it.
- A dependency with several licenses lets you choose one, so it is denied only when every choice is denied.
- Licenses are read from the POMs in your local repository, including parent POMs. The check never downloads anything. On a fresh machine the POMs are not there yet during `validate`, and you get "License could not be determined". Run the check in a later phase to avoid that (see below).

## Known vulnerabilities

```bash
mvn hygiene:check -Dhygiene.checkVulnerabilities=true
```

- This sends the coordinates and versions of your dependencies to [OSV.dev](https://osv.dev). Modules of the current build are left out. If you have other internal artifacts whose names are confidential, leave the check off or point `osvApiUrl` at a mirror.
- Critical and high vulnerabilities and malicious packages are ERROR, everything else is WARNING.
- The rating is the database's own word when it gives one. Otherwise it comes from the score of the CVSS 3.x vector. A vulnerability with neither, or with only a CVSS 4 vector, is UNKNOWN and a WARNING.
- If OSV can't be reached, or Maven runs with `-o`, you get one INFO finding and the build continues.

## SBOM

`validateSbom` checks that something else, such as [cyclonedx-maven-plugin](https://github.com/CycloneDX/cyclonedx-maven-plugin), generated a CycloneDX or SPDX file in `target/`. HygieneMojo does not generate one.

It also looks into the finished jar and compares: a library that is in there but not in the SBOM is a WARNING, and so is another version ([`HM-GOV-007`](rules/HM-GOV-007.md)). This finds libraries that are packed into other libraries. It needs a CycloneDX file in JSON and the phase `verify`.

## Limits and the right phase

**Only direct dependencies are checked** for licenses and vulnerabilities, not transitive ones. For full coverage, use a dedicated scanner as well.

License and SBOM checks look at files that exist only later in the build. Add a second execution for them:

```xml
<executions>
    <execution>
        <goals>
            <goal>check</goal>
        </goals>
    </execution>
    <execution>
        <id>supply-chain</id>
        <phase>verify</phase>
        <goals>
            <goal>check</goal>
        </goals>
        <configuration>
            <profile>SECURITY_ONLY</profile>
            <validateLicenses>true</validateLicenses>
        </configuration>
    </execution>
</executions>
```

Both executions write the same report files, so the later one wins. `SECURITY_ONLY` hides the SBOM rules, so use another profile if you set `validateSbom`.
