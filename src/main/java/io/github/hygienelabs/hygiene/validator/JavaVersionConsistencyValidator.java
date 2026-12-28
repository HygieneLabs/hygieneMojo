package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginManagement;
import org.codehaus.plexus.util.xml.Xpp3Dom;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

public final class JavaVersionConsistencyValidator implements HygieneValidator {

    private static final String RULE_ID = "HM-BLD-001";
    private static final String COMPILER_PLUGIN = "org.apache.maven.plugins:maven-compiler-plugin";
    private static final String PROP_JAVA = "java.version";

    @Override
    public List<Finding> validate(ValidationContext context) {
        Properties props = context.getProject().getProperties();
        if (props == null) {
            return List.of();
        }

        Plugin compiler = context.getProject().getPlugin(COMPILER_PLUGIN);
        Xpp3Dom config = compiler != null && compiler.getConfiguration() instanceof Xpp3Dom dom ? dom : null;
        CompilerVersion source  = compilerVersion(config, props, "source");
        CompilerVersion target  = compilerVersion(config, props, "target");
        CompilerVersion release = compilerVersion(config, props, "release");
        String java    = normalize(props.getProperty(PROP_JAVA));

        List<Finding> findings = new ArrayList<>();

        if (source == null && target == null && release == null && java == null) {
            PluginManagement management = context.getProject().getPluginManagement();
            Plugin managed = management == null ? null : management.getPluginsAsMap().get(COMPILER_PLUGIN);
            if (hasVersion(compiler) || hasVersion(managed)) {
                return List.of();
            }
            findings.add(Finding.of(
                    Severity.INFO,
                    getClass().getSimpleName(),
                    "No Java version properties or compiler plugin versions found in pom.xml."
                            + " Consider declaring <maven.compiler.release>21</maven.compiler.release>"
                            + " (or source/target) to ensure consistent bytecode across environments.",
                    RULE_ID, PomLocations.pom(context)
            ));
            return List.copyOf(findings);
        }

        CompilerVersion javaVersion = java == null ? null : new CompilerVersion(PROP_JAVA, java);
        List<VersionPair> pairs = List.of(
                new VersionPair(source, target,
                        " — these must match to produce consistent bytecode."),
                new VersionPair(javaVersion, source,
                        " — align these to avoid unexpected bytecode version."),
                new VersionPair(javaVersion, target,
                        " — align these to avoid unexpected bytecode version."),
                new VersionPair(release, source,
                        " — when using 'release', source and target are redundant."
                                + " Remove them or align values."),
                new VersionPair(release, target,
                        " — when using 'release', source and target are redundant."
                                + " Remove them or align values.")
        );
        for (VersionPair pair : pairs) {
            if (pair.first() != null && pair.second() != null
                    && !pair.first().value().equals(pair.second().value())) {
                findings.add(Finding.of(
                        Severity.WARNING,
                        getClass().getSimpleName(),
                        "Java version mismatch: " + pair.first().description()
                                + " but " + pair.second().description()
                                + pair.advice(),
                        RULE_ID, PomLocations.pom(context)
                ));
            }
        }

        return List.copyOf(findings);
    }

    private record VersionPair(CompilerVersion first, CompilerVersion second, String advice) {
    }

    private static CompilerVersion compilerVersion(Xpp3Dom config, Properties props, String name) {
        String value = configuredVersion(config, name);
        if (value != null) {
            return new CompilerVersion("maven-compiler-plugin." + name, value);
        }
        String property = "maven.compiler." + name;
        value = normalize(props.getProperty(property));
        return value == null ? null : new CompilerVersion(property, value);
    }

    private static String configuredVersion(Object config, String name) {
        Xpp3Dom parameter = config instanceof Xpp3Dom dom ? dom.getChild(name) : null;
        return normalize(parameter == null ? null : parameter.getValue());
    }

    private static boolean hasVersion(Plugin plugin) {
        return plugin != null && (hasVersion(plugin.getConfiguration())
                || plugin.getExecutions().stream().anyMatch(execution -> hasVersion(execution.getConfiguration())));
    }

    private static boolean hasVersion(Object config) {
        return configuredVersion(config, "release") != null
                || configuredVersion(config, "source") != null
                || configuredVersion(config, "target") != null;
    }

    private record CompilerVersion(String origin, String value) {
        String description() {
            return origin + "=" + value;
        }
    }

    private static String normalize(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String trimmed = raw.trim();
        // old-style naming: 1.8 -> 8
        if (trimmed.startsWith("1.") && trimmed.length() > 2) {
            return trimmed.substring(2);
        }
        return trimmed;
    }
}
