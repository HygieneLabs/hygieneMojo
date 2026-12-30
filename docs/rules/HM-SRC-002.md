# HM-SRC-002: Console output

**Severity:** WARNING · **Default:** off, turn it on with `-Dhygiene.checkSystemOut=true` · **Validator:** `SystemOutValidator`

`System.out`, `System.err` or `printStackTrace()` in the main sources. Test code is not checked.

`IO.println(...)` from `java.lang.IO`, a statically imported `out.println(...)`, and `e.printStackTrace(System.err)` are reported too. A class of your own named `IO`, a field named `out`, and `printStackTrace(writer)` are not.

## Why it matters

Console output has no level, no time and no thread, can't be turned off, and often doesn't reach the place where the logs are collected.

## Reported

`src/main/java/shop/Order.java`:

```java
package shop;

class Order {
    void pay() {
        System.out.println("paid");
    }
}
```

A method reference and `append` or `write` count too. `src/main/java/shop/Names.java`:

```java
package shop;

import java.util.List;

class Names {
    void print(List<String> names) {
        names.forEach(System.out::println);
        System.out.append("done");
    }
}
```

## Not reported

`src/main/java/shop/Order.java`:

```java
package shop;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class Order {
    private static final Logger log = LoggerFactory.getLogger(Order.class);

    void pay() {
        log.info("paid");
    }
}
```

## How to fix it

Use the logger of your project, and `log.error("...", e)` instead of `e.printStackTrace()`.

## Good to know

A command line program prints on purpose. The rule can't know that, so leave it off there.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-SRC-002"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-SRC-002` or `<disabledRules>` in the [pom](../configuration.md).
