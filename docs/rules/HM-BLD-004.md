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

The rule compares names only, so it works in the `validate` phase and reads no report of the build.

Only a class of its own counts. An interface, an enum and an annotation are never reported, and a class that is itself abstract is skipped because its tests run through the subclasses. A nested abstract class does not hide the class around it, and a test method that only appears in a comment or in a string does not make a class a test class.

Which names run comes from the build. If Surefire or Failsafe declares executions, those decide, because Maven lists `default-test` as an execution as well, so a pom that changes its includes replaces the default names. The plugin itself counts only when it has no executions. An include is read when it names a source file or a class file, and `!` in front of one takes a class away. When an include cannot be read, such as `%regex[...]` or a pattern that names neither a source nor a class file, the rule reports nothing rather than guessing.

A class can also run as part of a test suite, whatever its name is, which is why the rule is off by default.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-BLD-004"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-BLD-004` or `<disabledRules>` in the [pom](../configuration.md).
