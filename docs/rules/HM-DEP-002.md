# HM-DEP-002: Version range

**Severity:** ERROR / WARNING · **Default:** on · **Validator:** `DependencyVersionPinningValidator`

A dependency, a plugin or a dependency of a plugin has a version range such as `[1.0,2.0)`, or the version `LATEST` or `RELEASE`. For a managed dependency or a plugin in plugin management that nothing uses, it is a WARNING.

## Why it matters

Maven picks the newest version that fits, at the moment of the build. A new release of the library changes your software without a commit.

## Reported

`pom.xml`:

```xml
<dependencies>
    <dependency>
        <groupId>com.example</groupId>
        <artifactId>parser</artifactId>
        <version>[1.0,2.0)</version>
    </dependency>
</dependencies>
```

### With `LATEST`

`pom.xml`:

```xml
<dependencies>
    <dependency>
        <groupId>com.example</groupId>
        <artifactId>client</artifactId>
        <version>LATEST</version>
    </dependency>
</dependencies>
```

## Not reported

`pom.xml`:

```xml
<dependencies>
    <dependency>
        <groupId>com.example</groupId>
        <artifactId>parser</artifactId>
        <version>1.2.0</version>
    </dependency>
</dependencies>
```

### With `LATEST`

`pom.xml`:

```xml
<dependencies>
    <dependency>
        <groupId>com.example</groupId>
        <artifactId>client</artifactId>
        <version>1.2.0</version>
    </dependency>
</dependencies>
```

## How to fix it

Write the exact version that you use today. `mvn dependency:tree` shows it. Dependabot or Renovate tell you about new ones, with a pull request that you can test.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-DEP-002"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-DEP-002` or `<disabledRules>` in the [pom](../configuration.md).
