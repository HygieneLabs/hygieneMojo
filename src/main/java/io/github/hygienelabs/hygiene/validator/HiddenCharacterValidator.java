package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

// characters that make a file say something else than what a reviewer sees, but that a compiler or an ai agent reads
public final class HiddenCharacterValidator implements HygieneValidator {

    static final String RULE_ID = "HM-SRC-004";

    // nothing in these needs text that runs from right to left, comments included
    private static final Set<String> CODE_EXTENSIONS = Set.of(
            ".java", ".kt", ".kts", ".groovy", ".gradle", ".scala", ".sh", ".bat", ".cmd", ".ps1", ".sql",
            ".py", ".js", ".ts", ".jsx", ".tsx", ".go", ".tf", ".yml", ".yaml", ".vue", ".css", ".rb", ".php", ".rs", ".c", ".cs", ".mjs",
            ".proto");
    // files without an extension that run as code; a Jenkinsfile runs with the rights of the CI server
    private static final Set<String> CODE_NAMES =
            Set.of("Jenkinsfile", "Makefile", "makefile", "GNUmakefile", "mvnw", "gradlew", "CODEOWNERS");
    private static final Set<String> TEXT_EXTENSIONS = Set.of(
            ".xml", ".json", ".properties", ".toml", ".md", ".mdc", ".txt", ".html", ".adoc");

    private static final int BLACK_FLAG = 0x1F3F4;
    private static final int BYTE_ORDER_MARK = 0xFEFF;
    private static final int FIRST_HIDDEN = 0x115F;
    private static final int FIRST_RARE_SELECTOR = 0xE0100;
    // invisible, but they end up in files by copy and paste too
    private static final Set<Integer> BLANKS = Set.of(
            0x200B, 0x2060, 0x2061, 0x2062, 0x2063, 0x2064, 0x180E, BYTE_ORDER_MARK, 0x115F, 0x1160, 0x3164, 0xFFA0);

    private record Hidden(Severity severity, Set<Integer> characters) {}

    @Override
    public ValidationScope scope() {
        return ValidationScope.ROOT_ONLY;
    }

    @Override
    public List<Finding> validate(ValidationContext context) {
        Set<String> text = HygieneConfiguration.merge(
                TEXT_EXTENSIONS, context.getConfiguration().getAdditionalScannedExtensions());
        List<Finding> findings = new ArrayList<>();
        Set<String> reported = new HashSet<>();
        for (String path : RepositoryFiles.list(context)) {
            String name = ValidatorFileUtils.fileName(path);
            checkNames(path, reported, findings);
            boolean strict = ValidatorFileUtils.hasExtension(name, CODE_EXTENSIONS) || name.equals("pom.xml")
                    || name.startsWith("Dockerfile") || name.startsWith("Containerfile")
                    || CODE_NAMES.contains(name) || isHook(path) || isEnvFile(name)
                    || AgentFiles.isInstruction(path) || AgentFiles.isMcpConfig(path);
            if (strict || ValidatorFileUtils.hasExtension(name, text)) scanFile(context, path, strict, findings);
        }
        return List.copyOf(findings);
    }

    // git hooks have no ending, and they run on the computer of every developer
    private static boolean isHook(String path) {
        String normalized = "/" + path.replace("\\", "/");
        return normalized.contains("/.husky/") || normalized.contains("/.githooks/");
    }

    // a shell or docker compose reads .env files as commands and settings
    private static boolean isEnvFile(String name) {
        return name.equals(".env") || name.startsWith(".env.");
    }

    // Pay<U+200B>ment.java next to Payment.java looks like the same file in a review.
    // a folder is reported once, at the first file in it, because reports and the baseline need a file
    private void checkNames(String path, Set<String> reported, List<Finding> findings) {
        for (int end = 0; end < path.length(); end++) {
            end = path.indexOf('/', end);
            if (end < 0) end = path.length();
            String part = path.substring(0, end);
            Hidden hidden = find(ValidatorFileUtils.fileName(part), true, false);
            if (hidden == null || !reported.add(part)) continue;

            findings.add(Finding.of(hidden.severity(), getClass().getSimpleName(),
                    "Hidden characters in the name of " + withCodes(part) + " — " + names(hidden)
                            + ". The name looks like another one in a review.",
                    RULE_ID, FindingLocation.file(path)));
        }
    }

    // only for a path that has some. the folders above the reported name can have them too
    private static String withCodes(String path) {
        Set<Integer> hidden = find(path, true, false).characters();
        StringBuilder shown = new StringBuilder();
        for (int i = 0, c; i < path.length(); i += Character.charCount(c)) {
            c = path.codePointAt(i);
            if (hidden.contains(c)) shown.append(String.format("<U+%04X>", c));
            else
                shown.appendCodePoint(c);
        }
        return shown.toString();
    }

    private static String names(Hidden hidden) {
        return hidden.characters().stream()
                .map(c -> String.format("U+%04X %s", c, Character.getName(c)))
                .collect(Collectors.joining(", "));
    }

    private void scanFile(ValidationContext context, String path, boolean strict, List<Finding> findings) {
        List<String> lines = RepositoryFiles.readLines(context, path);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            // a byte order mark is normal at the very start
            if (i == 0 && line.startsWith("\uFEFF")) line = line.substring(1);
            Hidden hidden = find(line, strict, ValidatorFileUtils.isBundledScript(path, line));
            if (hidden == null) continue;

            findings.add(Finding.of(hidden.severity(), getClass().getSimpleName(),
                    "Hidden characters at " + path + ":" + (i + 1) + " — " + names(hidden)
                            + ". They don't show up in a review, so the line may not say what it seems to say.",
                    RULE_ID, FindingLocation.at(path, i + 1)));
        }
    }

    // null when the line has none. editors and markdown libraries need the characters themselves,
    // so in a bundled script only text in disguise is reported
    private static Hidden find(String line, boolean strict, boolean bundled) {
        Set<Integer> characters = new LinkedHashSet<>();
        Severity severity = Severity.WARNING;
        int selectors = 0;
        int firstSelector = 0;
        boolean mixed = false;
        boolean inFlag = false;
        for (int i = 0, c; i < line.length(); i += Character.charCount(c)) {
            c = line.codePointAt(i);
            if (c < FIRST_HIDDEN) {
                selectors = 0;
                inFlag = false;
                continue;
            }
            // the flags of england, scotland and wales are spelled with tag characters
            inFlag = c == BLACK_FLAG || (inFlag && isTag(c));

            if (!isVariationSelector(c)) {
                selectors = 0;
            } else if (selectors++ == 0) {
                firstSelector = c;
                mixed = false;
            } else if (c != firstSelector) {
                mixed = true;
            }

            // one variation selector belongs to an emoji, sometimes it is there twice by mistake
            if ((isTag(c) && !inFlag) || (selectors > 2 && mixed) || (selectors > 1 && c >= FIRST_RARE_SELECTOR)) {
                characters.add(c);
                severity = Severity.ERROR;
            } else if (!bundled && selectors > 2) {
                // the same selector again and again can't spell a text
                characters.add(c);
            } else if (!bundled && isDirectionOverride(c)) {
                characters.add(c);
                if (strict) severity = Severity.ERROR;
            } else if (!bundled && BLANKS.contains(c)) {
                characters.add(c);
            }
        }
        return characters.isEmpty() ? null : new Hidden(severity, characters);
    }

    private static boolean isDirectionOverride(int c) {
        return (c >= 0x202A && c <= 0x202E) || (c >= 0x2066 && c <= 0x2069);
    }

    private static boolean isTag(int c) {
        return c >= 0xE0000 && c <= 0xE007F;
    }

    private static boolean isVariationSelector(int c) {
        return (c >= 0xFE00 && c <= 0xFE0F) || (c >= FIRST_RARE_SELECTOR && c <= 0xE01EF);
    }
}
