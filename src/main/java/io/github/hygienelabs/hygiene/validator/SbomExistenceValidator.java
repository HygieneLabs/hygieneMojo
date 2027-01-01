package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.json.JsonReader;
import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public final class SbomExistenceValidator implements HygieneValidator {

    static final String MISSING = "HM-GOV-004";
    static final String EMPTY = "HM-GOV-005";

    // names relative to the build directory, so a pom that sets <directory>out</directory> works too
    private static final List<String> SBOM_NAMES = List.of(
            "bom.json",
            "bom.xml",
            "sbom.json",
            "sbom.xml",
            "classes/META-INF/sbom/bom.json",
            "classes/META-INF/sbom/bom.xml",
            // where spring boot 3 puts it
            "classes/META-INF/sbom/application.cdx.json",
            "site/bom.json",
            "site/bom.xml",
            "site/sbom.json",
            "site/sbom.xml");

    // the project itself is a <component> inside <metadata>, only the ones in the list count
    private static final Pattern XML_ENTRY = Pattern.compile(
            "<(?:\\w+:)?components>\\s*<(?:\\w+:)?component\\b|<(?:\\w+:)?packages>\\s*<\\w");

    @Override
    public ValidationScope scope() {
        return ValidationScope.ROOT_ONLY;
    }

    @Override
    public List<Finding> validate(ValidationContext context) {
        if (!context.getConfiguration().isValidateSbom()) return List.of();

        List<String> present = present(context);
        // all of them, a good one from an earlier build must not hide that the current one is broken
        if (!present.isEmpty()) {
            return present.stream()
                    .flatMap(path -> check(path, resolve(context.getProjectRoot(), path)).stream())
                    .toList();
        }
        return List.of(finding(MISSING,
                "No SBOM found in the build output (looked in "
                        + display(context.getProjectRoot(), buildDirectory(context))
                        + " for " + String.join(", ", SBOM_NAMES)
                        + " and *.spdx.json under site"
                        + "). Generate one, for example with cyclonedx-maven-plugin,"
                        + " and run this check in a later phase than the generator."));
    }

    static List<String> present(ValidationContext context) {
        return present(context.getProjectRoot(), buildDirectory(context));
    }

    /** The build directory Maven itself uses, falling back to the usual target. */
    static File buildDirectory(ValidationContext context) {
        File root = context.getProjectRoot();
        try {
            String directory = context.getProject().getBuild().getDirectory();
            if (directory != null && !directory.isBlank()) {
                File build = new File(directory);
                return build.isAbsolute() ? build : new File(root, directory);
            }
        } catch (RuntimeException ignored) {
            // a project without build info still gets the conventional location
        }
        return new File(root, "target");
    }

    private static List<String> present(File projectRoot, File buildDirectory) {
        Set<String> found = new LinkedHashSet<>();
        for (String name : SBOM_NAMES) {
            File candidate = new File(buildDirectory, name);
            if (candidate.isFile()) {
                found.add(display(projectRoot, candidate));
            }
        }
        // the SPDX plugin names its file after the project, e.g. target/site/shop-1.3.0.spdx.json
        for (File directory : List.of(buildDirectory, new File(buildDirectory, "site"))) {
            File[] spdx = directory.listFiles((dir, name) -> name.endsWith(".spdx.json"));
            if (spdx != null) {
                List<File> sorted = new ArrayList<>(List.of(spdx));
                sorted.sort((a, b) -> a.getName().compareTo(b.getName()));
                for (File candidate : sorted) {
                    if (candidate.isFile()) {
                        found.add(display(projectRoot, candidate));
                    }
                }
            }
        }
        return List.copyOf(found);
    }

    private static String display(File projectRoot, File candidate) {
        try {
            return projectRoot.toPath().relativize(candidate.toPath()).toString().replace(File.separatorChar, '/');
        } catch (IllegalArgumentException e) {
            return candidate.getPath();
        }
    }

    static File resolve(File projectRoot, String path) {
        File file = new File(path);
        return file.isAbsolute() ? file : new File(projectRoot, path);
    }

    private List<Finding> check(String path, File sbom) {
        try {
            String content = Files.readString(sbom.toPath());
            boolean listed = path.endsWith(".json") ? hasJsonEntries(content) : XML_ENTRY.matcher(content).find();
            return listed ? List.of() : List.of(finding(EMPTY, "SBOM lists no components: " + path));
        } catch (IOException | IllegalStateException e) {
            return List.of(finding(EMPTY, "SBOM could not be read: " + path + " (" + e.getMessage() + ")"));
        }
    }

    // cyclonedx calls them components, spdx packages
    private static boolean hasJsonEntries(String content) {
        Map<String, Object> sbom = JsonReader.parseObject(content);
        return isNonEmptyList(sbom.get("components")) || isNonEmptyList(sbom.get("packages"));
    }

    private static boolean isNonEmptyList(Object value) {
        return value instanceof List<?> l && !l.isEmpty();
    }

    // no location, the sbom is generated and so would never count as a changed file in baseline mode
    private Finding finding(String ruleId, String message) {
        return Finding.of(Severity.WARNING, getClass().getSimpleName(), message, ruleId);
    }
}
