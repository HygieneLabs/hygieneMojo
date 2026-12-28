package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SourceSuppressionValidator implements HygieneValidator {

    private static final String RULE_ID = "HM-SRC-005";
    private static final Set<String> SOURCE_EXTENSIONS = Set.of(".java", ".kt");
    private static final Pattern SUPPRESS_WARNINGS =
            Pattern.compile("@\\s*(?:[\\w$]+\\s*\\.\\s*)*SuppressWarnings\\b");
    private static final Pattern DISABLED =
            Pattern.compile("@\\s*(?:[\\w$]+\\s*\\.\\s*)*Disabled\\b");
    private static final Pattern NOSONAR = Pattern.compile("\\bNOSONAR\\b");

    // Preserve line breaks while masking comments and literals before looking for annotations.
    private static final Pattern NON_CODE = Pattern.compile(
            "(?s)/\\*.*?\\*/|//[^\\r\\n]*"
                    + "|\"\"\"(?:\\\\.|(?!\"\"\")[^\\\\])*+\"\"\""
                    + "|\"(?:\\\\.|[^\"\\\\])*+\"|'(?:\\\\.|[^'\\\\])*+'");

    @Override
    public ValidationScope scope() {
        return ValidationScope.ROOT_ONLY;
    }

    @Override
    public List<Finding> validate(ValidationContext context) {
        HygieneConfiguration configuration = context.getConfiguration();
        Integer suppressWarningsLimit = configuration.getSuppressWarningsLimit();
        Integer noSonarLimit = configuration.getNoSonarLimit();
        Integer disabledTestsLimit = configuration.getDisabledTestsLimit();
        if (suppressWarningsLimit == null && noSonarLimit == null && disabledTestsLimit == null) {
            return List.of();
        }

        File projectRoot = context.getProjectRoot();
        Optional<GitDiff.Changes> changes = configuration.isBaseline()
                ? GitDiff.changes(projectRoot, configuration.getBaselineBranch())
                : Optional.empty();
        boolean baselineApplied = configuration.isBaseline() && changes.isPresent();
        Path realRoot = realPath(projectRoot);

        MarkerCount suppressWarnings = new MarkerCount();
        MarkerCount noSonar = new MarkerCount();
        MarkerCount disabledTests = new MarkerCount();
        scanDirectory(projectRoot, projectRoot, realRoot, context, changes.orElse(null), baselineApplied,
                suppressWarnings, noSonar, disabledTests);

        List<Finding> findings = new ArrayList<>();
        addFinding(findings, suppressWarnings, suppressWarningsLimit,
                "@SuppressWarnings annotation", "@SuppressWarnings annotations", baselineApplied);
        addFinding(findings, noSonar, noSonarLimit,
                "NOSONAR comment marker", "NOSONAR comment markers", baselineApplied);
        addFinding(findings, disabledTests, disabledTestsLimit,
                "@Disabled annotation", "@Disabled annotations", baselineApplied);
        return List.copyOf(findings);
    }

    private static void scanDirectory(File projectRoot, File directory, Path realRoot, ValidationContext context,
                                      GitDiff.Changes changes, boolean baselineApplied,
                                      MarkerCount suppressWarnings, MarkerCount noSonar, MarkerCount disabledTests) {
        File[] entries = ValidatorFileUtils.listWithoutLinks(directory);
        if (entries == null) return;
        Arrays.sort(entries, Comparator.comparing(File::getName));

        for (File entry : entries) {
            if (entry.isDirectory()) {
                if (!ValidatorFileUtils.shouldSkipDirectory(entry, context)) {
                    scanDirectory(projectRoot, entry, realRoot, context, changes, baselineApplied,
                            suppressWarnings, noSonar, disabledTests);
                }
                continue;
            }

            String relativePath = ValidatorFileUtils.relativePath(projectRoot, entry);
            if (ValidatorFileUtils.hasExtension(entry.getName(), SOURCE_EXTENSIONS)) {
                countAnnotations(projectRoot, entry, relativePath, SUPPRESS_WARNINGS, realRoot, changes,
                        baselineApplied, suppressWarnings);
                countAnnotations(projectRoot, entry, relativePath, DISABLED, realRoot, changes,
                        baselineApplied, disabledTests);
            }
            if (ValidatorFileUtils.hasExtension(entry.getName(), TodoCommentValidator.SCANNED_EXTENSIONS)) {
                for (int line : TodoCommentValidator.commentMarkerLines(entry, NOSONAR)) {
                    if (isIncluded(projectRoot, entry, line, realRoot, changes, baselineApplied)) {
                        noSonar.add(relativePath, line);
                    }
                }
            }
        }
    }

    private static void countAnnotations(File projectRoot, File file, String relativePath, Pattern annotation,
                                         Path realRoot, GitDiff.Changes changes, boolean baselineApplied,
                                         MarkerCount count) {
        List<String> lines = ValidatorFileUtils.readLinesSilently(file);
        StringBuilder source = new StringBuilder();
        for (String line : lines) source.append(line).append('\n');
        String code = blankNonCode(source.toString());
        Matcher matcher = annotation.matcher(code);
        int scannedTo = 0;
        int lineNumber = 1;
        while (matcher.find()) {
            for (int i = scannedTo; i < matcher.start(); i++) {
                if (code.charAt(i) == '\n') lineNumber++;
            }
            scannedTo = matcher.start();
            if (isIncluded(projectRoot, file, lineNumber, realRoot, changes, baselineApplied)) {
                count.add(relativePath, lineNumber);
            }
        }
    }

    private static String blankNonCode(String source) {
        char[] characters = source.toCharArray();
        Matcher matcher = NON_CODE.matcher(source);
        while (matcher.find()) {
            for (int i = matcher.start(); i < matcher.end(); i++) {
                if (characters[i] != '\n' && characters[i] != '\r') characters[i] = ' ';
            }
        }
        return new String(characters);
    }

    private static boolean isIncluded(File projectRoot, File file, int line, Path realRoot,
                                      GitDiff.Changes changes, boolean baselineApplied) {
        if (!baselineApplied) return true;
        Path path = realRoot.resolve(ValidatorFileUtils.relativePath(projectRoot, file)).normalize();
        return changes.contains(path, line, line);
    }

    private static Path realPath(File root) {
        try {
            return root.toPath().toRealPath();
        } catch (IOException e) {
            return root.toPath().toAbsolutePath().normalize();
        }
    }

    private static void addFinding(List<Finding> findings, MarkerCount count, Integer limit,
                                   String singular, String plural, boolean baselineApplied) {
        if (limit == null || count.count <= limit || count.first == null) return;
        String message = count.count + (baselineApplied ? " new " : " ")
                + (count.count == 1 ? singular : plural)
                + " found (limit: " + limit + ").";
        findings.add(Finding.of(Severity.WARNING, SourceSuppressionValidator.class.getSimpleName(),
                message, RULE_ID, FindingLocation.at(count.first.path, count.first.line)));
    }

    private static final class MarkerCount {
        private int count;
        private Marker first;

        private void add(String path, int line) {
            count++;
            if (first == null) first = new Marker(path, line);
        }
    }

    private record Marker(String path, int line) {}
}
