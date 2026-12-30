package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SystemOutValidator implements HygieneValidator {

    private static final Set<String> SCANNED_EXTENSIONS = Set.of(".java");

    // a call needs its opening parenthesis, a method reference its ::
    private static final Pattern CONSOLE_CALL = Pattern.compile(
            "System\\s*\\.\\s*(out|err)\\s*(?:\\.\\s*(?:print|println|printf|format|append|write)\\s*\\("
                    + "|::\\s*(?:print|println|printf|format|append|write)\\b)"
                    + "|\\.\\s*printStackTrace\\s*\\(\\s*(?:System\\s*\\.\\s*(?:out|err)\\s*)?\\)");

    private static final Pattern IO_CALL = Pattern.compile(
            "(?<![\\w.])IO\\s*(?:\\.\\s*(?:print|println)\\s*\\(|::\\s*(?:print|println)\\b)");
    private static final Pattern JAVA_LANG_IO_CALL = Pattern.compile(
            "\\bjava\\s*\\.\\s*lang\\s*\\.\\s*IO\\s*\\.\\s*(?:print|println)\\b");

    private static final Pattern OUT_CALL = Pattern.compile(
            "(?<![\\w.])out\\s*(?:\\.\\s*(?:print|println|printf|format|append|write)\\s*\\("
                    + "|::\\s*(?:print|println|printf|format|append|write)\\b)");
    private static final Pattern ERR_CALL = Pattern.compile(
            "(?<![\\w.])err\\s*(?:\\.\\s*(?:print|println|printf|format|append|write)\\s*\\("
                    + "|::\\s*(?:print|println|printf|format|append|write)\\b)");
    private static final Pattern PRINTLN_CALL = Pattern.compile("(?<![\\w.])println\\s*\\(");
    private static final Pattern PRINT_CALL = Pattern.compile("(?<![\\w.])print\\s*\\(");

    @Override
    public ValidationScope scope() {
        return ValidationScope.ROOT_ONLY;
    }

    @Override
    public List<Finding> validate(ValidationContext context) {
        if (!context.getConfiguration().isCheckSystemOut()) return List.of();

        List<Finding> findings = new ArrayList<>();
        scanDirectory(context.getProjectRoot(), context.getProjectRoot(), findings, context);
        return List.copyOf(findings);
    }

    private void scanDirectory(File projectRoot, File directory, List<Finding> findings, ValidationContext context) {
        File[] entries = ValidatorFileUtils.listWithoutLinks(directory);
        if (entries == null) return;

        for (File entry : entries) {
            if (entry.isDirectory()) {
                if (ValidatorFileUtils.shouldSkipDirectory(entry, context)) continue;
                if (ValidatorFileUtils.isTestSourceDirectory(projectRoot, entry)) continue;
                scanDirectory(projectRoot, entry, findings, context);
            } else if (ValidatorFileUtils.hasExtension(entry.getName(), SCANNED_EXTENSIONS)) {
                scanFile(projectRoot, entry, findings);
            }
        }
    }

    private void scanFile(File projectRoot, File file, List<Finding> findings) {
        List<String> lines = ValidatorFileUtils.readLinesSilently(file);
        boolean siblingIo = file.getParentFile() != null && new File(file.getParentFile(), "IO.java").isFile();
        List<Pattern> patterns = patternsFor(String.join("\n", lines), siblingIo);
        State state = State.CODE;

        for (int i = 0; i < lines.size(); i++) {
            StringBuilder code = new StringBuilder();
            state = appendCode(lines.get(i), state, code);
            String call = findCall(code, code.length(), patterns);
            if (call == null && i + 1 < lines.size()) {
                StringBuilder next = new StringBuilder();
                appendCode(lines.get(i + 1), state, next);
                call = findCall(code + " " + next, code.length(), patterns);
            }
            if (call != null) {
                findings.add(Finding.of(Severity.WARNING,
                        getClass().getSimpleName(),
                        "Console output call detected: "
                                + ValidatorFileUtils.relativePath(projectRoot, file) + ":" + (i + 1)
                                + " — '" + call + "' should be replaced with a logger.",
                        "HM-SRC-002",
                        FindingLocation.at(ValidatorFileUtils.relativePath(projectRoot, file), i + 1)
                ));
            }
        }
    }

    private static List<Pattern> patternsFor(String source, boolean siblingIo) {
        List<Pattern> patterns = new ArrayList<>();
        patterns.add(CONSOLE_CALL);
        boolean otherIo = Pattern.compile(
                "(?m)^\\s*import\\s+(?:static\\s+)?(?!java\\.lang\\.IO(?:\\.|;))"
                        + "[\\w.]+\\.IO(?:\\.[\\w*]+)?\\s*;")
                .matcher(source).find();
        boolean ownIo = siblingIo || Pattern.compile("\\b(?:class|interface|enum|record)\\s+IO\\b").matcher(source).find();
        boolean javaLangIo = Pattern.compile("(?m)^\\s*import\\s+(?:static\\s+)?java\\.lang\\.IO(?:\\.|\\s|;)").matcher(source).find();
        boolean reportIo = javaLangIo || (!otherIo && !ownIo);
        if (reportIo) patterns.add(IO_CALL);
        patterns.add(JAVA_LANG_IO_CALL);
        if (staticImport(source, "System", "out")) patterns.add(OUT_CALL);
        if (staticImport(source, "System", "err")) patterns.add(ERR_CALL);
        if (reportIo && staticImport(source, "IO", "println")) patterns.add(PRINTLN_CALL);
        if (reportIo && staticImport(source, "IO", "print")) patterns.add(PRINT_CALL);
        return patterns;
    }

    private static boolean staticImport(String source, String type, String member) {
        return Pattern.compile(
                "(?m)^\\s*import\\s+static\\s+java\\.lang\\." + type + "\\.(?:" + member + "|\\*)\\s*;")
                .matcher(source).find();
    }

    private static String findCall(CharSequence code, int limit, List<Pattern> patterns) {
        for (Pattern pattern : patterns) {
            Matcher m = pattern.matcher(code);
            if (m.find() && m.start() < limit) {
                return m.group().replaceAll("\\s+", "");
            }
        }
        return null;
    }

    private enum State { CODE, BLOCK_COMMENT, TEXT_BLOCK }

    // copies the line without its comments and literals, and returns the state for the next line
    private static State appendCode(String line, State state, StringBuilder code) {
        int i = 0;
        while (i < line.length()) {
            char c = line.charAt(i);
            if (state == State.BLOCK_COMMENT) {
                if (line.startsWith("*/", i)) {
                    state = State.CODE;
                    code.append(' ');
                    i += 2;
                } else {
                    i++;
                }
            } else if (line.startsWith("\"\"\"", i)) {
                state = state == State.TEXT_BLOCK ? State.CODE : State.TEXT_BLOCK;
                code.append(' ');
                i += 3;
            } else if (state == State.TEXT_BLOCK) {
                i += c == '\\' ? 2 : 1;
            } else if (line.startsWith("//", i)) {
                break;
            } else if (line.startsWith("/*", i)) {
                state = State.BLOCK_COMMENT;
                i += 2;
            } else if (c == '"' || c == '\'') {
                code.append(' ');
                i = endOfLiteral(line, i);
            } else {
                code.append(c);
                i++;
            }
        }
        return state;
    }

    private static int endOfLiteral(String line, int start) {
        char quote = line.charAt(start);
        int i = start + 1;
        while (i < line.length()) {
            if (line.charAt(i) == '\\') {
                i += 2;
            } else if (line.charAt(i++) == quote) {
                return i;
            }
        }
        return line.length();
    }
}
