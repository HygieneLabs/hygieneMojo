# HM-DEP-005: Plugin without a version

**Severity:** WARNING / INFO · **Default:** on · **Validator:** `PluginVersionPinningValidator`

A plugin in `<build>`, `<reporting>` or a `<profile>` has no version, and neither `<pluginManagement>` nor a parent sets one. It is an INFO when the version comes from Maven itself, as for the compiler plugin.

## Why it matters

Maven takes the newest version, or the one that belongs to the installed Maven. The build then depends on the day or the machine.

## Reported

`pom.xml`:

```xml
<build>
    <plugins>
        <plugin>
            <groupId>org.codehaus.mojo</groupId>
            <artifactId>exec-maven-plugin</artifactId>
        </plugin>
    </plugins>
</build>
```

### In a profile

`pom.xml`:

```xml
<profiles>
    <profile>
        <id>release</id>
        <build>
            <plugins>
                <plugin>
                    <groupId>org.codehaus.mojo</groupId>
                    <artifactId>exec-maven-plugin</artifactId>
                </plugin>
            </plugins>
        </build>
    </profile>
</profiles>
```

## Not reported

`pom.xml`:

```xml
<build>
    <plugins>
        <plugin>
            <groupId>org.codehaus.mojo</groupId>
            <artifactId>exec-maven-plugin</artifactId>
            <version>3.6.2</version>
        </plugin>
    </plugins>
</build>
```

### In a profile, with the version in pluginManagement

`pom.xml`:

```xml
<build>
    <pluginManagement>
        <plugins>
            <plugin>
                <groupId>org.codehaus.mojo</groupId>
                <artifactId>exec-maven-plugin</artifactId>
                <version>3.6.2</version>
            </plugin>
        </plugins>
    </pluginManagement>
</build>
<profiles>
    <profile>
        <id>release</id>
        <build>
            <plugins>
                <plugin>
                    <groupId>org.codehaus.mojo</groupId>
                    <artifactId>exec-maven-plugin</artifactId>
                </plugin>
            </plugins>
        </build>
    </profile>
</profiles>
```

## How to fix it

Add the version, here or in the `<pluginManagement>` of the parent.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-DEP-005"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-DEP-005` or `<disabledRules>` in the [pom](../configuration.md).
