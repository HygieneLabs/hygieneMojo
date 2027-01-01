# HM-SRC-005: Source suppressions and disabled tests

**Severity:** WARNING · **Default:** off until a limit is set · **Validator:** `SourceSuppressionValidator`

Counts three kinds independently:

- `@SuppressWarnings` and Kotlin `@Suppress` annotations in Java and Kotlin source files.
- `NOSONAR` markers in source comments, not in strings or ordinary code.
- JUnit `@Disabled`, JUnit 4 `@Ignore` and TestNG `@Test(enabled = false)` annotations, including those in `src/test`.

A kind is not checked until its limit is configured. Each limit is a fixed number; a WARNING is reported only when the count is greater than that limit. In baseline mode, only markers on changed lines are counted.

Configure the checks independently:

- For `@SuppressWarnings` and Kotlin `@Suppress`, turn it on with `-Dhygiene.suppressWarningsLimit=0`.
- For `NOSONAR`, turn it on with `-Dhygiene.noSonarLimit=0`.
- For disabled tests, turn it on with `-Dhygiene.disabledTestsLimit=0`.

## Why it matters

Suppressions can be necessary, but they can also hide growing technical debt. A fixed limit makes each exception visible without banning legitimate uses.

## Reported

`src/main/java/shop/Order.java`:

```java
package shop;

@SuppressWarnings("unchecked")
class Order {}
```

### A NOSONAR comment

`src/main/java/shop/LegacyOrder.java`:

```java
package shop;

class LegacyOrder {
    void send() { sendNow(); } // NOSONAR
}
```

### A disabled test

`src/test/java/shop/OrderTest.java`:

```java
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

class OrderTest {
    @Test
    @Disabled("waiting for the replacement")
    void oldCase() {}
}
```

### A Kotlin warning suppression

`src/main/kotlin/shop/Orders.kt`:

```kotlin
@file:Suppress("UNCHECKED_CAST")

package shop

fun orders(values: Any): List<String> = values as List<String>
```

### A disabled JUnit 4 test

`src/test/java/shop/LegacyOrderTest.java`:

```java
import org.junit.Ignore;
import org.junit.Test;

public class LegacyOrderTest {
    @Test
    @Ignore("waiting for the replacement")
    public void oldCase() {}
}
```

### A disabled TestNG test

`src/test/java/shop/OrderTest.java`:

```java
import org.testng.annotations.Test;

class OrderTest {
    @Test(enabled = false)
    public void oldCase() {}
}
```

## Not reported

`src/main/java/shop/Order.java`:

```java
package shop;

class Order {
    void send() {
        sendNow();
    }
}
```

## How to fix it

Remove suppressions that are no longer needed. For a necessary `@SuppressWarnings` and Kotlin `@Suppress`, keep it as narrow as possible and explain why it is safe. Fix the underlying issue behind `NOSONAR`, or keep the comment only when the warning is genuinely a false positive. Re-enable disabled tests or remove obsolete tests.

Set each limit to the number of existing markers you have today. New markers above that number then produce a WARNING. When baseline mode is on, only markers added since the baseline branch are counted.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-SRC-005"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-SRC-005` or `<disabledRules>` in the [pom](../configuration.md).
