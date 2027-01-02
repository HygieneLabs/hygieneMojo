# Custom rules

Write your own rule, put it in a jar, and add the jar to the plugin's `<dependencies>`.

```java
public class ArtifactIdRule extends AbstractHygieneRule {

    @Override
    public String ruleId() {
        return "ACME-001";
    }

    @Override
    public String displayName() {
        return "Artifact id prefix";
    }

    @Override
    public List<Finding> evaluate(ValidationContext context) {
        String artifactId = context.getProject().getArtifactId();
        if (artifactId.startsWith("acme-")) return List.of();
        return List.of(Finding.of(Severity.ERROR, displayName(),
                "artifactId must start with acme-: " + artifactId, ruleId(), FindingLocation.file("pom.xml")));
    }
}
```

1. In the rule's project, add `hygiene-maven-plugin` and `maven-core` as `provided` dependencies.
2. List the class name in `src/main/resources/META-INF/services/io.github.hygienelabs.hygiene.spi.HygieneRule`.
3. Add the jar to the plugin:

```xml
<plugin>
    <groupId>io.github.hygienelabs</groupId>
    <artifactId>hygiene-maven-plugin</artifactId>
    <version>0.9.0</version>
    <dependencies>
        <dependency>
            <groupId>com.acme</groupId>
            <artifactId>acme-hygiene-rules</artifactId>
            <version>1.0.0</version>
        </dependency>
    </dependencies>
</plugin>
```

Findings appear under the rule's `displayName()` in the log and in both reports. Rules run in every module. Override `scope()` to return `ROOT_ONLY` for repository-wide rules. `spi.FileUtils` has helpers for scanning files. If a rule throws, the error is logged and the build continues. [src/it/custom-rule](https://github.com/HygieneLabs/hygieneMojo/tree/main/src/it/custom-rule) is a complete example.

## Rules built before 0.8.0

With 0.8.0 the groupId and the Java package changed from `io.github.abhinandanjoshii` to `io.github.hygienelabs`. A rule that was built for an older version doesn't run anymore, and the log shows an error that names it. To move it:

1. Change the groupId of `hygiene-maven-plugin` in the rule's pom.
2. Replace `io.github.abhinandanjoshii.hygiene` with `io.github.hygienelabs.hygiene` in the imports.
3. Rename the file in `META-INF/services` to `io.github.hygienelabs.hygiene.spi.HygieneRule`.
4. Build the rule again.
