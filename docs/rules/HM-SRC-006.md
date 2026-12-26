# HM-SRC-006: A library already has this method

**Severity:** INFO · **Default:** off, turn it on with `-Dhygiene.checkExistingHelpers=true` · **Validator:** `ExistingHelperValidator`

A static method that you added or changed has the same name and fitting types as one in a library of your project. INFO without a file means that the two could not be compared.

## Why it matters

Small helpers such as `isBlank` or `sha256Hex` are written again and again, by people and even more by AI tools, which often don't know what the project already uses. Every copy has to be read, tested and fixed on its own. A review rarely notices it, because the new code looks fine.

## Reported

`src/main/java/shop/Texts.java`, new in a project that has Commons Lang in its pom:

```java
package shop;

class Texts {
    static boolean isBlank(String text) {
        return text == null || text.trim().isEmpty();
    }
}
```

```text
isBlank(String) at src/main/java/shop/Texts.java:4 is also in commons-lang3 3.20.0: StringUtils.isBlank(CharSequence). If it does the same, use that one.
```

## Not reported

`src/main/java/shop/Texts.java`, because it passes the work on:

```java
package shop;

import org.apache.commons.lang3.StringUtils;

class Texts {
    static boolean isBlank(String text) {
        return StringUtils.isBlank(text);
    }
}
```

## How to fix it

Read what the method of the library does. If it is the same, call it and delete yours. If yours does something else on purpose, a clearer name helps the next reader too.

## Good to know

- It is a hint, not proof. The rule compares names and types, not what the code does. In six open source projects it found 185 methods. About 160 of them did the same as the library, 7 did something else, and the rest differed in details.
- Only code that changed since `baselineBranch` is checked, and only main sources.
- The libraries are Commons Lang, IO, Codec and Collections, Guava and Spring Core. They have to be in your pom, in a scope other than `test`. For Spring Core, a Spring Boot starter is enough. A library that only comes along with another one is never suggested.
- The jar of the library has to be in the local repository. On a fresh machine it isn't there yet in the phase `validate`, so run the check after `compile`, for example in `process-classes` or `verify`.
- Methods with types of your own project, without parameters, or with names that say little, such as `create` or `getName`, are left out.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-SRC-006"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-SRC-006` or `<disabledRules>` in the [pom](../configuration.md).
