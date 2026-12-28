# HM-DEP-001: SNAPSHOT version

**Severity:** ERROR / WARNING · **Default:** on · **Validator:** `SnapshotDependencyValidator`

A dependency, a plugin, a dependency of a plugin or the parent has a version that ends with `-SNAPSHOT`, or with the date and time of one SNAPSHOT, such as `1.0.0-20251225.101112-3`. Modules of the same build are fine. For a managed dependency or a plugin in plugin management that nothing uses, it is a WARNING. So it is for a dependency, a managed dependency or a plugin in a profile that isn't active.

## Why it matters

A SNAPSHOT can change every day. Today's build and tomorrow's build of the same commit can behave differently, and a release that needs one can't be built again when it is deleted.

## Reported

`pom.xml`:

```xml
<dependencies>
    <dependency>
        <groupId>com.example</groupId>
        <artifactId>parser</artifactId>
        <version>1.2.0-SNAPSHOT</version>
    </dependency>
</dependencies>
```

### In a plugin

`pom.xml`:

```xml
<build>
    <plugins>
        <plugin>
            <groupId>com.example</groupId>
            <artifactId>demo-maven-plugin</artifactId>
            <version>2.0.0-SNAPSHOT</version>
        </plugin>
    </plugins>
</build>
```

### In an inactive profile

`pom.xml`:

```xml
<profiles>
    <profile>
        <id>release</id>
        <dependencies>
            <dependency>
                <groupId>com.example</groupId>
                <artifactId>client</artifactId>
                <version>1.0-SNAPSHOT</version>
            </dependency>
        </dependencies>
    </profile>
</profiles>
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

### In a plugin

`pom.xml`:

```xml
<build>
    <plugins>
        <plugin>
            <groupId>com.example</groupId>
            <artifactId>demo-maven-plugin</artifactId>
            <version>2.0.0</version>
        </plugin>
    </plugins>
</build>
```

## How to fix it

Use a released version. If you need a change that isn't released yet, publish it under a version of your own in your repository, for example `1.2.0-shop-1`.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-DEP-001"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-DEP-001` or `<disabledRules>` in the [pom](../configuration.md).
