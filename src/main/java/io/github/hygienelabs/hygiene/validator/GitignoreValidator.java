package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class GitignoreValidator implements HygieneValidator {

    static final String RULE_ID = "HM-GOV-003";

    // covered when git would ignore one of the sample files, so .env* counts as much as .env
    private record PatternGroup(String label, List<String> suggestions, List<String> samples, Severity severity) {}

    private static final String TARGET_SAMPLE = "target/any.file";
    // each module has one of its own
    private static final PatternGroup BUILD_OUTPUT = new PatternGroup("Maven build output (target)",
            List.of("target/", "target"), List.of(TARGET_SAMPLE), Severity.WARNING);

    private static final List<PatternGroup> DEFAULT_PATTERN_GROUPS = List.of(
            BUILD_OUTPUT,
            new PatternGroup(".env files",
                    List.of(".env"), List.of(".env"), Severity.WARNING),
            // Maven compiles classes into target/, so ignoring target/ already covers them
            new PatternGroup("Compiled class files (*.class)",
                    List.of("*.class"), List.of("any/Name.class", "target/classes/Name.class"), Severity.INFO),
            new PatternGroup("Log files (*.log)",
                    List.of("*.log"), List.of("any-name.log"), Severity.INFO),
            new PatternGroup("IntelliJ module files (*.iml)",
                    List.of("*.iml"), List.of("any-name.iml"), Severity.INFO),
            new PatternGroup("IntelliJ workspace (.idea)",
                    List.of(".idea/", ".idea"), List.of(".idea/workspace.xml"), Severity.INFO),
            new PatternGroup("Private key files (*.pem, *.key)",
                    List.of("*.pem", "*.key"), List.of("any-name.pem", "any-name.key"), Severity.INFO),
            new PatternGroup("Local config overrides",
                    List.of("application-local.properties", "application-local.yml"),
                    List.of("application-local.properties", "application-local.yml",
                            "src/main/resources/application-local.properties",
                            "src/main/resources/application-local.yml"), Severity.INFO)
    );

    @Override
    public ValidationScope scope() {
        return ValidationScope.ROOT_ONLY;
    }

    @Override
    public List<Finding> validate(ValidationContext context) {
        File root = context.getProjectRoot();
        File gitignoreFile = new File(root, ".gitignore");

        if (!gitignoreFile.exists() || !gitignoreFile.isFile()) {
            return List.of(Finding.of(
                    Severity.WARNING,
                    getClass().getSimpleName(),
                    ".gitignore not found — no files are excluded from version control.",
                    RULE_ID
            ));
        }

        List<String> lines = ValidatorFileUtils.readGitignoreLines(root);
        Set<String> activeEntries = parseActiveEntries(lines);
        GitignorePatterns patterns = GitignorePatterns.parse(lines);

        FindingLocation location = FindingLocation.file(".gitignore");
        List<Finding> findings = new ArrayList<>();

        for (PatternGroup group : DEFAULT_PATTERN_GROUPS) {
            if (group.samples().stream().noneMatch(patterns::isIgnored)) {
                findings.add(Finding.of(
                        group.severity(),
                        getClass().getSimpleName(),
                        ".gitignore is missing a pattern for: " + group.label()
                                + ". Add one of: " + group.suggestions(),
                        RULE_ID, location
                ));
            } else if (group.equals(BUILD_OUTPUT)) {
                List<String> modules = modulesWithTargetNotIgnored(context, patterns);
                if (!modules.isEmpty()) {
                    findings.add(Finding.of(
                            group.severity(),
                            getClass().getSimpleName(),
                            ".gitignore is missing a pattern for: " + group.label()
                                    + " in the modules: " + String.join(", ", modules)
                                    + ". Add one of: " + group.suggestions(),
                            RULE_ID, location
                    ));
                }
            }
        }

        for (String pattern : context.getConfiguration()
                .getAdditionalRequiredGitignorePatterns()) {
            if (!activeEntries.contains(normalizeEntry(pattern))) {
                findings.add(Finding.of(
                        Severity.WARNING,
                        getClass().getSimpleName(),
                        ".gitignore is missing configured required pattern: '" + pattern + "'",
                        RULE_ID, location
                ));
            }
        }

        return List.copyOf(findings);
    }

    // the folders of the modules below the root, relative to it and with /
    private static List<String> modulesWithTargetNotIgnored(ValidationContext context,
                                                            GitignorePatterns rootPatterns) {
        Path root = context.getProjectRoot().toPath().toAbsolutePath().normalize();
        return context.getReactorProjects().stream()
                .map(module -> module.getBasedir().toPath().toAbsolutePath().normalize())
                .filter(module -> module.startsWith(root) && !module.equals(root))
                .filter(module -> !isTargetIgnored(root, module, rootPatterns))
                .map(module -> relative(root, module))
                .sorted()
                .toList();
    }

    // by the .gitignore of the root, of the module or of a folder in between
    private static boolean isTargetIgnored(Path root, Path module, GitignorePatterns rootPatterns) {
        Path target = module.resolve(TARGET_SAMPLE);
        if (rootPatterns.isIgnored(relative(root, target))) return true;
        for (Path folder = module; !folder.equals(root); folder = folder.getParent()) {
            if (Files.isRegularFile(folder.resolve(".gitignore"))
                    && GitignorePatterns.parse(ValidatorFileUtils.readGitignoreLines(folder.toFile()))
                    .isIgnored(relative(folder, target))) {
                return true;
            }
        }
        return false;
    }

    private static String relative(Path folder, Path path) {
        return folder.relativize(path).toString().replace(File.separatorChar, '/');
    }

    private static Set<String> parseActiveEntries(List<String> lines) {
        Set<String> entries = new HashSet<>();
        for (String raw : lines) {
            String trimmed = raw.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            entries.add(normalizeEntry(trimmed));
        }
        return entries;
    }

    /**
     * Removes the {@code ./} and the leading {@code /} that git accepts in front of a pattern, so that a configured
     * {@code /build/} matches a line of {@code /build/} or {@code build/} in the .gitignore. The message still shows
     * the pattern as it was configured.
     */
    private static String normalizeEntry(String pattern) {
        String trimmed = pattern.trim();
        if (trimmed.startsWith("./")) trimmed = trimmed.substring(2);
        if (trimmed.startsWith("/"))  trimmed = trimmed.substring(1);
        return trimmed;
    }
}
