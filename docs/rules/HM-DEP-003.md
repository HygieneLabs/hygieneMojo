# HM-DEP-003: Test library in the wrong scope

**Severity:** WARNING · **Default:** on · **Validator:** `DependencyVersionPinningValidator`

A library for tests, such as JUnit, Mockito, AssertJ, Testcontainers or H2, is not in the scope `test`.

The check also covers libraries such as `reactor-test`, `mockwebserver` and Spring Boot's `-test` modules. Production dependencies such as `reactor-core` and `okhttp` can stay in compile scope.

## Why it matters

It ends up in your application, and in every project that depends on yours. That makes both bigger and adds code that nobody needs there.

## Reported

`pom.xml`:

```xml
<dependencies>
    <dependency>
        <groupId>org.assertj</groupId>
        <artifactId>assertj-core</artifactId>
        <version>3.27.7</version>
    </dependency>
</dependencies>
```

## Not reported

`pom.xml`:

```xml
<dependencies>
    <dependency>
        <groupId>org.assertj</groupId>
        <artifactId>assertj-core</artifactId>
        <version>3.27.7</version>
        <scope>test</scope>
    </dependency>
</dependencies>
```

## How to fix it

Add `<scope>test</scope>`. If you write a library that helps with tests, it needs them in `compile`. Add a [waiver](../existing-projects.md#waivers) or turn the rule off there.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-DEP-003"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-DEP-003` or `<disabledRules>` in the [pom](../configuration.md).
