# HM-DEP-004: Dependency declared twice

**Severity:** WARNING · **Default:** on · **Validator:** `DuplicateDependencyValidator`

The same dependency is in `<dependencies>` or in `<dependencyManagement>` twice, with the same type and classifier.

## Why it matters

Maven silently keeps the last one. Whoever updates the version of the first one changes nothing.

## Reported

`pom.xml`:

```xml
<dependencies>
    <dependency>
        <groupId>com.example</groupId>
        <artifactId>parser</artifactId>
        <version>1.2.0</version>
    </dependency>
    <dependency>
        <groupId>com.example</groupId>
        <artifactId>parser</artifactId>
        <version>1.3.0</version>
    </dependency>
</dependencies>
```

### Two versions in dependencyManagement

`pom.xml`:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>com.example</groupId>
            <artifactId>parser</artifactId>
            <version>1.2.0</version>
        </dependency>
        <dependency>
            <groupId>com.example</groupId>
            <artifactId>parser</artifactId>
            <version>1.3.0</version>
        </dependency>
    </dependencies>
</dependencyManagement>
```

## Not reported

`pom.xml`:

```xml
<dependencies>
    <dependency>
        <groupId>com.example</groupId>
        <artifactId>parser</artifactId>
        <version>1.3.0</version>
    </dependency>
</dependencies>
```

### Managed dependency used in a project

`pom.xml`:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>com.example</groupId>
            <artifactId>parser</artifactId>
            <version>1.3.0</version>
        </dependency>
    </dependencies>
</dependencyManagement>
<dependencies>
    <dependency>
        <groupId>com.example</groupId>
        <artifactId>parser</artifactId>
    </dependency>
</dependencies>
```

## How to fix it

Delete one of them. `mvn dependency:tree` shows which version is really used.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-DEP-004"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-DEP-004` or `<disabledRules>` in the [pom](../configuration.md).
