# Supply chain checks

All of these checks are off by default.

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

`validateSbom` checks that something else, such as [cyclonedx-maven-plugin](https://github.com/CycloneDX/cyclonedx-maven-plugin), generated a CycloneDX or SPDX file in the build directory, `target` by default. HygieneMojo does not generate one.

It also looks into the finished jar and compares: a library that is in there but not in the SBOM is a WARNING, and so is another version ([`HM-GOV-007`](rules/HM-GOV-007.md)). If it is packed inside somebody else's jar, you can't change that, so it is only an INFO. It needs a CycloneDX file in JSON and the phase `verify`.

## Updated libraries

```bash
mvn hygiene:check -Dhygiene.checkHiddenClasses=true
```

- This compares your poms with the ones on `baselineBranch`. For each library with another version it downloads the jar and the source jar, and reports classes that have no source and that the old version didn't have ([`HM-DEP-006`](rules/HM-DEP-006.md)).
- Libraries that come along with another one are checked too, because an update of one starter can change fifty of them.
- It uses the repositories, mirrors and passwords that Maven has anyway. If a download fails, or Maven runs with `-o`, you get an INFO finding and the build continues.

## What the plugins do

A Maven plugin can do everything that you can do on your computer. HygieneMojo can record what each plugin does during the build: the servers it talks to, the programs it starts, the files it writes outside of `target`, and whether it reads places such as `~/.ssh` or `~/.aws`. You commit that as a list. When an update makes a plugin do more, the build fails and names it ([`HM-BLD-003`](rules/HM-BLD-003.md)).

### Set it up

1. Turn it on. It has to be in the `<configuration>` of the plugin, not of an execution:

    ```xml
    <plugin>
        <groupId>io.github.hygienelabs</groupId>
        <artifactId>hygiene-maven-plugin</artifactId>
        <version>0.9.0</version>
        <extensions>true</extensions>
        <configuration>
            <recordBuild>true</recordBuild>
        </configuration>
    </plugin>
    ```

2. Run a build. It only writes `target/hygiene-build-record.json`, so that you can look at it first.
3. Save the list, read it and commit it:

    ```bash
    mvn verify -Dhygiene.updateBuildList=true
    ```

`hygiene-build.json` is in the directory that Maven is started from, and looks like this:

```json
{
  "com.example:example-maven-plugin": {
    "servers": [
      "schema.example.com:443"
    ],
    "writes": [
      "src/main/generated/**"
    ]
  },
  "org.apache.maven.plugins:maven-surefire-plugin": {
    "programs": [
      "java"
    ]
  }
}
```

From then on, everything that isn't in the list fails the build. An update only adds entries, so run it once for each kind of build that you have, for example also with `-P release`. To start again, delete the file. There are no versions of the plugins in it, because an update shouldn't do more than the old version.

An entry can be a pattern: `*` for a part of a name, `**` for folders as well. That helps when a name is different in each build.

To try it on a project without a change in its pom, give Maven the jar of the plugin:

```bash
mvn verify -Dmaven.ext.class.path=hygiene-maven-plugin-0.9.0.jar -Dhygiene.recordBuild=true
```

### How it works

Java has a recorder built in, the [Flight Recorder](https://docs.oracle.com/en/java/javase/21/jfapi/why-use-jfr-api.html). HygieneMojo starts it with the build and gives each event to the goal that ran on the same thread. A thread belongs to the goal that made it, also when it does something later. When several goals run at the same time and nothing says which one it was, the message names all of them, and the list allows it for all of them. For an exact list, save it in a build without `-T`.

Some ways to copy a file aren't in a recording. So `git status` runs before and after the build too. A file that only git noticed is a WARNING, because it can also have been you with an editor.

The arguments of a program are never written down, because they can hold a password. For a script such as `sh -c "cd web && npm install"`, the list has the programs in it, here `npm`. If the script is too difficult to read with certainty, the list only has `sh`.

### What it can't see

- It reports, it doesn't block. When the build fails, the plugin has already run.
- A plugin that wants to hide can do so, because it runs in the same JVM. This finds surprises and careless updates. It is no sandbox.
- What a program does after a plugin has started it isn't recorded. That includes the JVM of the tests.
- Behind a proxy, only the proxy is visible. DNS and other UDP traffic, connections that were refused, and environment variables that a plugin reads aren't recorded either.
- It starts after Maven has read the poms. Extensions in `.mvn/extensions.xml` can run before that. What an extension does between the goals counts as Maven.
- It needs a JVM with the Flight Recorder. Without one, the build goes on with a warning.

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
