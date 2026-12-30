# HM-BLD-004: Test class that never runs

**Severity:** WARNING · **Default:** off, turn it on with `-Dhygiene.checkTestNaming=true` · **Validator:** `TestNamingValidator`

Maven picks the test classes it runs by file name. A class that matches none of the names of Surefire, and none of Failsafe when the build has that plugin, is skipped without a message, even when its tests would fail.

## Why it matters

A test that never runs still looks like coverage in the repository. `PaymentTest1` sits next to `PaymentTest`, nobody notices that only one of them runs, and the build stays green while the behaviour it checks is broken. Two test methods that always fail in such a class were enough to show that the build still passes.

## Reported

`src/test/java/shop/PaymentTest1.java`:

```java
package shop;

import org.junit.jupiter.api.Test;

class PaymentTest1 {
    @Test
    void pays() {
    }
}
```

## Not reported

`src/test/java/shop/PaymentTest.java`:

```java
package shop;

import org.junit.jupiter.api.Test;

class PaymentTest {

    @Test
    void pays() {
    }
}
```

## How to fix it

Rename the class so that its name matches one of the names Maven runs: `PaymentTest`, `TestPayment`, `PaymentTests` or `PaymentTestCase`. An integration test that needs Failsafe is called `CheckoutIT` or `ITCheckout`, and the build has to configure the `maven-failsafe-plugin` for those to run.

## Good to know

The rule compares names only, so it works in the `validate` phase and reads no report of the build. If the build sets its own `<includes>` or `<excludes>` for Surefire or Failsafe, those count instead of the default names.

A class can also run as part of a test suite, whatever its name is, which is why the rule is off by default. Abstract classes are never reported, because their tests run through the subclasses.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-BLD-004"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-BLD-004` or `<disabledRules>` in the [pom](../configuration.md).
