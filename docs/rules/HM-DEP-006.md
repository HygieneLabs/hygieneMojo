# HM-DEP-006: Library has a class without source

**Severity:** WARNING / INFO · **Default:** off, turn it on with `-Dhygiene.checkHiddenClasses=true` · **Validator:** `HiddenClassValidator`

A library that you updated has classes that aren't in its source jar, and the old version didn't have them. It is only an INFO when the library is new in your project, or when something could not be checked.

## Why it matters

Whoever looks at an update reads the source. What runs is the jar. Maven Central wants both, but it doesn't check that they belong together. So somebody with a stolen account can add a class to a release, and nobody sees it in the source. The [backdoor in XZ Utils](https://nvd.nist.gov/vuln/detail/CVE-2024-3094) was hidden in a similar way: a part of it was only in the release files.

## Reported

`text-tools` comes along with `report-starter`, which got an update:

```text
com.example:text-tools 1.4.2 (through com.example:report-starter) has 1 class without source that 1.4.1 didn't have: text/Updater.class
```

A file that is a class but has another name, such as `logo.dat`, is reported too.

## Not reported

- A class without source that the old version had too. Many libraries contain a copy of another one.
- An update of a library that never had a source jar.
- Classes that Lombok or the compiler of Kotlin, Scala or Groovy made from a file in the source jar.
- Modules of your own build.

## How to fix it

Look at the class in your IDE, which can turn it back into Java code, and compare it with what the release notes say. Often it is a copy of another library. Then it is fine, and the package name usually says which one it is.

If you find no reason for it, stay with the old version and ask the people who make the library.

## Good to know

- The old version is the one on `baselineBranch`. Without a change in a pom there is nothing to do. In CI, the checkout needs the history, for example with `fetch-depth: 0`.
- Libraries that come along with another one are checked as well. The finding is at the dependency in your pom that brings it in.
- It downloads the jar and the source jar of each updated library from the repositories of your project. An update of Spring Boot with more than 60 jars took one minute, and the next run took 7 seconds. Offline, you get an INFO.
- In 174 updates of 88 well-known libraries, 165 had no finding. The other 9 were right but harmless, mostly new copies of other libraries.
- It doesn't find bad code that is in the source jar too, that was added to a class which has a source, or that is in a class without a name, such as `Texts$1`. It doesn't look into a jar inside of the jar. In Kotlin, Scala and Groovy only the name of the outer class is compared.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-DEP-006"` and the library in `match`, for example `"match": "com.example:text-tools"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-DEP-006` or `<disabledRules>` in the [pom](../configuration.md).
