# HM-BLD-001: Different Java versions

**Severity:** WARNING / INFO · **Default:** on · **Validator:** `JavaVersionConsistencyValidator`

`maven.compiler.source`, `maven.compiler.target`, `maven.compiler.release` and `java.version` in the pom don't agree. Compiler plugin configuration also counts. When no version is set, you get an INFO.

## Why it matters

Which one wins depends on the plugin that reads it. The code may be compiled for another Java version than you think, and then fails with `UnsupportedClassVersionError` where it runs.

## Reported

`pom.xml`:

```xml
<properties>
    <maven.compiler.source>17</maven.compiler.source>
    <maven.compiler.target>21</maven.compiler.target>
</properties>
```

### `java.version` and `maven.compiler.release` differ

`pom.xml`:

```xml
<properties>
    <java.version>17</java.version>
    <maven.compiler.release>21</maven.compiler.release>
</properties>
```

### Docker image with an older Java runtime

`pom.xml`:

```xml
<properties>
    <maven.compiler.release>21</maven.compiler.release>
</properties>
```

`Dockerfile`:

```dockerfile
FROM eclipse-temurin:17-jre
```

## Not reported

`pom.xml`:

```xml
<properties>
    <maven.compiler.release>21</maven.compiler.release>
</properties>
```

### Docker image with a matching Java runtime

`pom.xml`:

```xml
<properties>
    <maven.compiler.release>21</maven.compiler.release>
</properties>
```

`Dockerfile`:

```dockerfile
FROM eclipse-temurin:21-jre
```

## How to fix it

Set only `maven.compiler.release`. With Spring Boot's parent, set only `java.version`.

## Good to know

The rule reads `source`, `target` and `release` from the effective `maven-compiler-plugin` configuration. A value there overrides the corresponding property. Versions found only in an execution or in `pluginManagement` also prevent the missing-version INFO. The rule does not compare those declarations independently, since an execution may intentionally use a different Java version.

## The Dockerfile

The pom and the Dockerfile can name different Java versions, and the application then fails at startup because the bytecode is newer than the runtime. The rule looks for Dockerfiles in the folder of the module and under `src/main/docker`, including names such as Quarkus' `src/main/docker/Dockerfile.jvm` and `jvm.Dockerfile`. It reads the last stage of each file, since that is the stage that runs, and the finding names the file it came from. It reports a WARNING when its image names an older Java than the pom.

The version comes from the start of the tag, so `eclipse-temurin:17-jre`, `amazoncorretto:21-alpine` and `openjdk:11` are understood. Some images name the version in the image itself instead, as in `registry.access.redhat.com/ubi9/openjdk-17-runtime:1.20`, where the tag is only the version of the image; the version in the name counts there, and the tag is left alone. An `ARG` default before the `FROM` line is used, as in `ARG JAVA_VERSION=17` with `FROM eclipse-temurin:${JAVA_VERSION}-jre`; an `ARG` without a default, which only `--build-arg` could fill, stays quiet. Distroless names carry the version in the image name, as in `gcr.io/distroless/java17-debian12`. A digest after `@` is ignored, `FROM --platform=...` is skipped, and a stage that starts from an earlier one (`FROM base`) is resolved to the image of that stage.

These stay quiet: an image of the same or a newer version, a tag that does not start with a version such as `alpine3.19` or `ol8-java17`, an image that is no JDK such as `nginx:1.25`, and a project without a Dockerfile.

GitHub Actions, `.java-version` and `.sdkmanrc` are not read yet.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-BLD-001"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-BLD-001` or `<disabledRules>` in the [pom](../configuration.md).
