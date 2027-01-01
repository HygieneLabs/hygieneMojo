package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class MergeConflictValidator implements HygieneValidator {

    private static final Set<String> DEFAULT_SCANNED_EXTENSIONS = Set.of(
            ".java", ".xml", ".yml", ".yaml", ".properties",
            ".json", ".md", ".txt", ".html", ".sql", ".groovy", ".kt",
            ".js", ".jsx", ".mjs", ".ts", ".tsx", ".vue", ".css", ".scss", ".svg", ".py", ".scala", ".go",
            ".jsp", ".ftl", ".proto", ".graphql", ".gradle", ".kts", ".sh", ".bat", ".ps1", ".toml",
            ".tf", ".conf", ".ini", ".adoc", ".rst", ".csv", ".feature", "Dockerfile"
    );

    private static final Set<String> SCANNED_FILENAMES = Set.of(
            "Jenkinsfile", "Makefile", ".env.example", ".gitattributes", "CODEOWNERS");

    @Override
    public ValidationScope scope() {
        return ValidationScope.ROOT_ONLY;
    }

    @Override
    public List<Finding> validate(ValidationContext context) {
        Set<String> extensions = HygieneConfiguration.merge(
                DEFAULT_SCANNED_EXTENSIONS,
                context.getConfiguration().getAdditionalScannedExtensions()
        );

        List<Finding> findings = new ArrayList<>();
        scanDirectory(context.getProjectRoot(), extensions, findings, context);
        return List.copyOf(findings);
    }

    private void scanDirectory(File directory, Set<String> extensions,
                               List<Finding> findings, ValidationContext context) {
        File[] entries = ValidatorFileUtils.listWithoutLinks(directory);
        if (entries == null) return;

        for (File entry : entries) {
            if (entry.isDirectory()) {
                if (!ValidatorFileUtils.shouldSkipDirectory(entry, context)) {
                    scanDirectory(entry, extensions, findings, context);
                }
            } else if (SCANNED_FILENAMES.contains(entry.getName()) || ValidatorFileUtils.hasExtension(entry.getName(), extensions)) {
                scanFile(context.getProjectRoot(), entry, findings);
            }
        }
    }

    private void scanFile(File projectRoot, File file, List<Finding> findings) {
        List<String> lines = ValidatorFileUtils.readLinesSilently(file);
        boolean inConflict = false;

        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).stripLeading();
            boolean marker;
            if (isMarker(line, '<')) {
                marker = true;
                inConflict = true;
            } else if (isMarker(line, '>')) {
                marker = true;
                inConflict = false;
            } else {
                // a bare ======= is also a markdown heading underline, only trust it inside a block
                marker = inConflict && (line.strip().equals("=======") || isMarker(line, '|'));
            }

            if (marker) {
                findings.add(Finding.of(
                        Severity.ERROR,
                        getClass().getSimpleName(),
                        "Unresolved merge conflict marker at "
                                + ValidatorFileUtils.relativePath(projectRoot, file) + ":" + (i + 1)
                                + " — '" + line.trim() + "'",
                        "HM-SRC-001",
                        FindingLocation.at(ValidatorFileUtils.relativePath(projectRoot, file), i + 1)
                ));
            }
        }
    }

    static boolean isMarker(String line, char c) {
        if (line.length() < 7) return false;
        for (int i = 0; i < 7; i++) {
            if (line.charAt(i) != c) return false;
        }
        return line.length() == 7 || line.charAt(7) == ' ';
    }
}
