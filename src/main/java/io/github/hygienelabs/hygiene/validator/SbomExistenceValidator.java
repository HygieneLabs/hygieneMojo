package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import io.github.hygienelabs.hygiene.json.JsonReader;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public final class SbomExistenceValidator implements HygieneValidator {

    static final String MISSING = "HM-GOV-004";
    static final String EMPTY = "HM-GOV-005";

    private static final List<String> SBOM_PATHS = List.of(
            "target/bom.json",
            "target/bom.xml",
            "target/sbom.json",
            "target/sbom.xml",
            "target/classes/META-INF/sbom/bom.json",
            "target/classes/META-INF/sbom/bom.xml",
            // where spring boot 3 puts it
            "target/classes/META-INF/sbom/application.cdx.json"
    );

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

        List<String> present = present(context.getProjectRoot());
        // all of them, a good one from an earlier build must not hide that the current one is broken
        if (!present.isEmpty()) {
            return present.stream()
                    .flatMap(path -> check(path, new File(context.getProjectRoot(), path)).stream())
                    .toList();
        }
        return List.of(finding(MISSING, "No SBOM found in the build output (looked for " + String.join(", ", SBOM_PATHS)
                + "). Generate one, for example with cyclonedx-maven-plugin,"
                + " and run this check in a later phase than the generator."));
    }

    static List<String> present(File projectRoot) {
        return SBOM_PATHS.stream().filter(path -> new File(projectRoot, path).isFile()).toList();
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
