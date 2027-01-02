---
template: home.html
---

<div class="only-on-github" markdown>

# HygieneMojo

HygieneMojo is an open-source Maven plugin that checks the repository itself: the settings of AI agents, dependencies, secrets, commits and migrations. Compilers, linters and most scanners don't look at these.

![Files fly through a glowing gate. Three of them are stopped: a prompt injection, an API key in .mcp.json and an MCP server without a fixed version. After the fix, they pass](images/demo.svg)

</div>

It needs Java 17 and Maven 3.6.3 or newer. Try it on any project, without changing anything:

```bash
mvn io.github.hygienelabs:hygiene-maven-plugin:0.9.0:check
```

To run it in every build, add it to your `pom.xml`:

```xml
<build>
    <plugins>
        <plugin>
            <groupId>io.github.hygienelabs</groupId>
            <artifactId>hygiene-maven-plugin</artifactId>
            <version>0.9.0</version>
            <executions>
                <execution>
                    <goals>
                        <goal>check</goal>
                    </goals>
                </execution>
            </executions>
        </plugin>
    </plugins>
</build>
```

## Where to go next

- [Rules](rules.md): what is checked. Each rule has a page with an example and the fix.
- [Configuration](configuration.md): all settings and the policy profiles.
- [Existing projects](existing-projects.md): start without cleaning up first.
- [Reports and CI](ci.md): GitHub Code Scanning, the GitHub Action, pull requests and multi-module builds.
- [Compare the compiled code](compare.md): proof that a change only touches comments or formatting.
- [Supply chain checks](supply-chain.md): licenses, vulnerabilities, SBOMs and what the Maven plugins do.
- [Custom rules](custom-rules.md): write your own rule in Java.
- [How accurate the rules are](accuracy.md): measured in seven well-known projects.

The code is on [GitHub](https://github.com/HygieneLabs/hygieneMojo). Questions and wrong findings are welcome as an [issue](https://github.com/HygieneLabs/hygieneMojo/issues/new/choose).
