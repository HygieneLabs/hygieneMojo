package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TodoCommentValidator implements HygieneValidator {

    static final Set<String> SCANNED_EXTENSIONS = Set.of(
            ".java", ".xml", ".yml", ".yaml", ".properties",
            ".json", ".md", ".sql", ".groovy", ".kt",
            ".kts", ".gradle", ".scala", ".js", ".sh", ".py"
    );

    static boolean isScannedFile(String fileName) {
        return ValidatorFileUtils.hasExtension(fileName, SCANNED_EXTENSIONS)
                || SecretPatterns.isDockerfile(fileName);
    }

    // whole words only, otherwise BUG matches DEBUG and XXX matches xxxl
    private static final Pattern TODO_MARKER =
            Pattern.compile("\\b(TODO|FIXME|HACK|XXX|NOSONAR|BUG)\\b");

    private static final int MAX_REPORTED_FILES = 5;
    private static final int MAX_REPORTED_LINES = 5;

    @Override
    public ValidationScope scope() {
        return ValidationScope.ROOT_ONLY;
    }

    @Override
    public List<Finding> validate(ValidationContext context) {
        if (!context.getConfiguration().isCheckTodos()) return List.of();

        int threshold = context.getConfiguration().getTodoThreshold();

        Map<String, List<Integer>> fileLines = new TreeMap<>();
        int[] totalCount = {0};

        scanDirectory(context.getProjectRoot(), context.getProjectRoot(), fileLines, totalCount, context);

        int total = totalCount[0];
        if (total == 0) return List.of();

        List<Map.Entry<String, List<Integer>>> rankedFiles = fileLines.entrySet().stream()
                .sorted(Comparator.<Map.Entry<String, List<Integer>>>comparingInt(e -> e.getValue().size())
                        .reversed()
                        .thenComparing(Map.Entry::getKey))
                .toList();

        Map.Entry<String, List<Integer>> first = rankedFiles.get(0);
        FindingLocation location = FindingLocation.at(first.getKey(), first.getValue().get(0));
        String summary = buildSummary(total, rankedFiles, threshold);
        Severity severity = total > threshold ? Severity.WARNING : Severity.INFO;

        return List.of(Finding.of(severity, getClass().getSimpleName(), summary, "HM-SRC-003", location));
    }

    private void scanDirectory(File projectRoot, File directory, Map<String, List<Integer>> fileLines,
                               int[] totalCount, ValidationContext context) {
        File[] entries = ValidatorFileUtils.listWithoutLinks(directory);
        if (entries == null) return;

        for (File entry : entries) {
            if (entry.isDirectory()) {
                if (ValidatorFileUtils.shouldSkipDirectory(entry, context)) continue;
                if (ValidatorFileUtils.isTestSourceDirectory(projectRoot, entry)) continue;
                scanDirectory(projectRoot, entry, fileLines, totalCount, context);
            } else if (isScannedFile(entry.getName())) {
                scanFile(projectRoot, entry, fileLines, totalCount);
            }
        }
    }

    private void scanFile(File projectRoot, File file, Map<String, List<Integer>> fileLines, int[] totalCount) {
        List<String> lines = ValidatorFileUtils.readLinesSilently(file);
        String relativePath = ValidatorFileUtils.relativePath(projectRoot, file);
        CommentStyle style = commentStyle(file.getName());
        boolean singleQuoteBlocks = file.getName().toLowerCase(Locale.ROOT).endsWith(".groovy");
        ScanState state = ScanState.CODE;

        for (int i = 0; i < lines.size(); i++) {
            StringBuilder comment = new StringBuilder();
            state = extractComment(lines.get(i), style, singleQuoteBlocks, state, comment);
            if (!comment.isEmpty() && TODO_MARKER.matcher(comment).find()) {
                totalCount[0]++;
                fileLines.computeIfAbsent(relativePath, k -> new ArrayList<>()).add(i + 1);
            }
        }
    }

    static List<Integer> commentMarkerLines(File file, Pattern marker) {
        if (!isScannedFile(file.getName())) return List.of();
        return commentMarkerLines(file, ValidatorFileUtils.readLinesSilently(file), marker);
    }

    static List<Integer> commentMarkerLines(File file, List<String> lines, Pattern marker) {
        if (!isScannedFile(file.getName())) return List.of();
        CommentStyle style = commentStyle(file.getName());
        boolean singleQuoteBlocks = file.getName().toLowerCase(Locale.ROOT).endsWith(".groovy");
        ScanState state = ScanState.CODE;
        List<Integer> markerLines = new ArrayList<>();

        for (int i = 0; i < lines.size(); i++) {
            StringBuilder comment = new StringBuilder();
            state = extractComment(lines.get(i), style, singleQuoteBlocks, state, comment);
            Matcher matcher = marker.matcher(comment);
            while (matcher.find()) markerLines.add(i + 1);
        }
        return markerLines;
    }

    private enum CommentStyle { C_STYLE, XML_HTML, YAML, PROPERTIES, SQL, HASH }

    private enum ScanState { CODE, BLOCK_COMMENT, TRIPLE_DOUBLE_QUOTE, TRIPLE_SINGLE_QUOTE }

    private static CommentStyle commentStyle(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".xml") || lower.endsWith(".md")) return CommentStyle.XML_HTML;
        if (lower.endsWith(".yml") || lower.endsWith(".yaml")) return CommentStyle.YAML;
        if (lower.endsWith(".properties")) return CommentStyle.PROPERTIES;
        if (lower.endsWith(".sql")) return CommentStyle.SQL;
        if (lower.endsWith(".sh") || lower.endsWith(".py") || SecretPatterns.isDockerfile(fileName)) {
            return CommentStyle.HASH;
        }
        return CommentStyle.C_STYLE;
    }

    private static ScanState extractComment(String line, CommentStyle style, boolean singleQuoteBlocks,
                                            ScanState state, StringBuilder comment) {
        return switch (style) {
            case C_STYLE -> extractCStyle(line, singleQuoteBlocks, state, comment);
            case XML_HTML -> extractXmlHtml(line, state, comment);
            case YAML -> {
                extractYaml(line, comment);
                yield ScanState.CODE;
            }
            case PROPERTIES -> {
                String trimmed = line.trim();
                if (trimmed.startsWith("#") || trimmed.startsWith("!")) comment.append(trimmed, 1, trimmed.length());
                yield ScanState.CODE;
            }
            case SQL -> extractSql(line, state, comment);
            case HASH -> extractHash(line, state, comment);
        };
    }

    private static ScanState extractCStyle(String line, boolean singleQuoteBlocks, ScanState state,
                                           StringBuilder comment) {
        int i = 0;
        while (i < line.length()) {
            if (state == ScanState.BLOCK_COMMENT) {
                int end = line.indexOf("*/", i);
                if (end < 0) {
                    comment.append(line, i, line.length());
                    return ScanState.BLOCK_COMMENT;
                }
                comment.append(line, i, end).append(' ');
                state = ScanState.CODE;
                i = end + 2;
            } else if (state == ScanState.TRIPLE_DOUBLE_QUOTE || state == ScanState.TRIPLE_SINGLE_QUOTE) {
                String delim = state == ScanState.TRIPLE_DOUBLE_QUOTE ? "\"\"\"" : "'''";
                if (line.startsWith(delim, i)) {
                    state = ScanState.CODE;
                    i += 3;
                } else {
                    i += line.charAt(i) == '\\' ? 2 : 1;
                }
            } else if (line.startsWith("\"\"\"", i)) {
                state = ScanState.TRIPLE_DOUBLE_QUOTE;
                i += 3;
            } else if (singleQuoteBlocks && line.startsWith("'''", i)) {
                state = ScanState.TRIPLE_SINGLE_QUOTE;
                i += 3;
            } else if (line.startsWith("//", i)) {
                comment.append(line, i + 2, line.length());
                return ScanState.CODE;
            } else if (line.startsWith("/*", i)) {
                state = ScanState.BLOCK_COMMENT;
                i += 2;
            } else if (line.charAt(i) == '"' || line.charAt(i) == '\'' || line.charAt(i) == '`') {
                i = endOfLiteral(line, i);
            } else {
                i++;
            }
        }
        return state;
    }

    private static ScanState extractXmlHtml(String line, ScanState state, StringBuilder comment) {
        int i = 0;
        while (i < line.length()) {
            if (state == ScanState.BLOCK_COMMENT) {
                int end = line.indexOf("-->", i);
                if (end < 0) {
                    comment.append(line, i, line.length());
                    return ScanState.BLOCK_COMMENT;
                }
                comment.append(line, i, end).append(' ');
                state = ScanState.CODE;
                i = end + 3;
            } else {
                int start = line.indexOf("<!--", i);
                if (start < 0) return ScanState.CODE;
                state = ScanState.BLOCK_COMMENT;
                i = start + 4;
            }
        }
        return state;
    }

    private static void extractYaml(String line, StringBuilder comment) {
        int i = 0;
        int flowDepth = 0;
        boolean valueStart = true;
        while (i < line.length()) {
            char c = line.charAt(i);
            if (valueStart && c == '"') {
                i = endOfLiteral(line, i);
                valueStart = false;
            } else if (valueStart && c == '\'') {
                i = endOfDoubledQuoteLiteral(line, i, '\'');
                valueStart = false;
            } else if (c == '#' && (i == 0 || Character.isWhitespace(line.charAt(i - 1)))) {
                comment.append(line, i + 1, line.length());
                return;
            } else if (Character.isWhitespace(c)) {
                i++;
            } else if (c == ',' || c == '[' || c == '{') {
                if (c == '[' || c == '{') flowDepth++;
                valueStart = true;
                i++;
            } else if (c == ':' && isYamlMappingColon(line, i, flowDepth)) {
                valueStart = true;
                i++;
            } else if ((c == '-' || c == '?') && valueStart
                    && (i + 1 == line.length() || Character.isWhitespace(line.charAt(i + 1)))) {
                i++;
            } else {
                if ((c == ']' || c == '}') && flowDepth > 0) flowDepth--;
                valueStart = false;
                i++;
            }
        }
    }

    private static boolean isYamlMappingColon(String line, int i, int flowDepth) {
        if (i + 1 == line.length() || Character.isWhitespace(line.charAt(i + 1))) return true;
        if (flowDepth == 0) return false;
        char next = line.charAt(i + 1);
        return next == '"' || next == '\'' || next == '[' || next == '{';
    }

    private static ScanState extractSql(String line, ScanState state, StringBuilder comment) {
        int i = 0;
        while (i < line.length()) {
            if (state == ScanState.BLOCK_COMMENT) {
                int end = line.indexOf("*/", i);
                if (end < 0) {
                    comment.append(line, i, line.length());
                    return ScanState.BLOCK_COMMENT;
                }
                comment.append(line, i, end).append(' ');
                state = ScanState.CODE;
                i = end + 2;
            } else if (line.startsWith("--", i)) {
                comment.append(line, i + 2, line.length());
                return ScanState.CODE;
            } else if (line.startsWith("/*", i)) {
                state = ScanState.BLOCK_COMMENT;
                i += 2;
            } else if (line.charAt(i) == '\'' || line.charAt(i) == '"') {
                i = endOfDoubledQuoteLiteral(line, i, line.charAt(i));
            } else {
                i++;
            }
        }
        return state;
    }

    private static ScanState extractHash(String line, ScanState state, StringBuilder comment) {
        int i = 0;
        while (i < line.length()) {
            if (state == ScanState.TRIPLE_DOUBLE_QUOTE || state == ScanState.TRIPLE_SINGLE_QUOTE) {
                String delim = state == ScanState.TRIPLE_DOUBLE_QUOTE ? "\"\"\"" : "'''";
                if (line.startsWith(delim, i)) {
                    state = ScanState.CODE;
                    i += 3;
                } else {
                    i += line.charAt(i) == '\\' ? 2 : 1;
                }
            } else if (line.charAt(i) == '#' && (i == 0 || Character.isWhitespace(line.charAt(i - 1)))) {
                comment.append(line, i + 1, line.length());
                return ScanState.CODE;
            } else if (line.startsWith("\"\"\"", i)) {
                state = ScanState.TRIPLE_DOUBLE_QUOTE;
                i += 3;
            } else if (line.startsWith("'''", i)) {
                state = ScanState.TRIPLE_SINGLE_QUOTE;
                i += 3;
            } else if (line.charAt(i) == '"' || line.charAt(i) == '\'') {
                i = endOfLiteral(line, i);
            } else {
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

    private static int endOfDoubledQuoteLiteral(String line, int start, char quote) {
        int i = start + 1;
        while (i < line.length()) {
            if (line.charAt(i) == quote) {
                if (i + 1 < line.length() && line.charAt(i + 1) == quote) {
                    i += 2;
                } else {
                    return i + 1;
                }
            } else {
                i++;
            }
        }
        return line.length();
    }

    private static String buildSummary(int total, List<Map.Entry<String, List<Integer>>> rankedFiles, int threshold) {
        StringBuilder sb = new StringBuilder();
        sb.append(total).append(" TODO/FIXME/HACK ")
                .append(total == 1 ? "comment" : "comments").append(" found");
        if (total > threshold) {
            sb.append(" (threshold: ").append(threshold).append(" — consider tracking these as issues)");
        }
        sb.append(".");

        int shown = Math.min(rankedFiles.size(), MAX_REPORTED_FILES);
        for (int i = 0; i < shown; i++) {
            Map.Entry<String, List<Integer>> entry = rankedFiles.get(i);
            sb.append("\n    ").append(entry.getKey())
                    .append(": ").append(entry.getValue().size())
                    .append(" (").append(formatLines(entry.getValue())).append(")");
        }
        if (rankedFiles.size() > shown) {
            int remaining = rankedFiles.size() - shown;
            sb.append("\n    ... and ").append(remaining).append(" more ")
                    .append(remaining == 1 ? "file" : "files");
        }

        return sb.toString();
    }

    private static String formatLines(List<Integer> lines) {
        StringBuilder sb = new StringBuilder(lines.size() == 1 ? "line " : "lines ");
        int shown = Math.min(lines.size(), MAX_REPORTED_LINES);
        for (int i = 0; i < shown; i++) {
            if (i > 0) sb.append(", ");
            sb.append(lines.get(i));
        }
        if (lines.size() > shown) sb.append(", ...");
        return sb.toString();
    }
}
