package io.github.hygienelabs.hygiene.validator;

import org.apache.maven.model.Model;
import org.apache.maven.project.MavenProject;

import java.util.Objects;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PomModels {

    private static final Pattern PROPERTY = Pattern.compile("\\$\\{([^${}]+)}");

    private PomModels() {}

    // the effective model already collapses duplicates and fills in plugin versions,
    // so checks about what the user actually wrote need the raw pom
    static Model raw(MavenProject project) {
        Model original = project.getOriginalModel();
        return original != null ? original : project.getModel();
    }

    // the raw model still has ${...} in it. unknown properties are left as they are
    static String interpolate(MavenProject project, String value) {
        return interpolate(project, new Properties(), value);
    }

    // the properties of a profile override the ones of the project
    static String interpolate(MavenProject project, Properties overrides, String value) {
        // a property can refer to another one, or in a broken pom to itself
        for (int i = 0; i < 5 && value != null && value.contains("${"); i++) {
            value = PROPERTY.matcher(value).replaceAll(m -> Matcher.quoteReplacement(Objects.requireNonNullElse(
                    overrides.getProperty(m.group(1), property(project, m.group(1))), m.group())));
        }
        return value;
    }

    private static String property(MavenProject project, String name) {
        return switch (name) {
            case "project.version", "pom.version", "version" -> project.getVersion();
            case "project.groupId", "pom.groupId", "groupId" -> project.getGroupId();
            case "project.parent.version" -> project.getModel().getParent() == null
                    ? null : project.getModel().getParent().getVersion();
            default -> project.getProperties().getProperty(name);
        };
    }
}
