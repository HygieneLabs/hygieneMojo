package io.github.hygienelabs.hygiene.validator;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// finds the maven commands in the code parts of an instruction file, and the names they use
final class MavenCommands {

    enum Kind { PROFILE, MODULE, TEST }

    record Use(Kind kind, String name, int line) {}

    private static final Pattern FENCE = Pattern.compile("^[\\s>]*(`{3,}|~{3,})(.*)$");
    private static final Pattern SPAN = Pattern.compile("(?<!`)(`+)(?!`)(.+?)(?<!`)\\1(?!`)");
    private static final Set<String> MAVEN = Set.of("mvn", "mvn.cmd", "mvnw", "mvnw.cmd");
    // what can stand in front of a command
    private static final Set<String> PREFIXES = Set.of("$", ">", "-", "run:", "RUN", "sudo", "time", "call", "exec", "env");
    private static final Pattern REDIRECTION = Pattern.compile("\\d?>.*");
    private static final Pattern ASSIGNMENT = Pattern.compile("\\w+=.*");
    private static final Pattern NAME = Pattern.compile("[\\w.-]*\\w[\\w.-]*");
    private static final Pattern MODULE = Pattern.compile("\\.|(?:[\\w.-]*:)?[\\w./\\\\-]*\\w[\\w./\\\\-]*");
    private static final Pattern CLASS = Pattern.compile("(?:[A-Za-z_]\\w*\\.)*[A-Za-z_]\\w*");
    // ClassName, MyTest or YourTestClass stand for the name of any test
    private static final Pattern EXAMPLE = Pattern.compile("(?:.*\\.)?(?:My|Your|Some)?(?:Tests?|IT|Class|Name)+");

    private MavenCommands() {}

    static List<Use> find(List<String> lines) {
        List<Use> uses = new ArrayList<>();
        String fence = null;
        StringBuilder joined = new StringBuilder();
        int start = 0;
        boolean moved = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            Matcher marker = FENCE.matcher(line);
            if (fence == null) {
                // backticks after the marker make it inline code and not a block
                if (marker.matches() && !(marker.group(1).startsWith("`") && marker.group(2).contains("`"))) {
                    fence = marker.group(1);
                    moved = false;
                } else {
                    for (Matcher span = SPAN.matcher(line); span.find();) {
                        read(span.group(2), i + 1, false, uses);
                    }
                }
                continue;
            }
            boolean closes = marker.matches() && marker.group(1).startsWith(fence) && marker.group(2).isBlank();
            if (!closes) {
                if (joined.isEmpty()) start = i + 1;
                String text = line.stripTrailing();
                // sh, powershell and cmd continue a line in different ways
                if (text.endsWith(" \\") || text.endsWith(" `") || text.endsWith(" ^")) {
                    joined.append(text, 0, text.length() - 1);
                    continue;
                }
                joined.append(text);
            }
            if (!joined.isEmpty()) moved = read(joined.toString(), start, moved, uses);
            joined.setLength(0);
            if (closes) fence = null;
        }
        // a block that is never closed ends with the file
        if (!joined.isEmpty()) read(joined.toString(), start, moved, uses);
        return uses;
    }

    // moved is true after a cd, the commands then run in a folder that we don't know
    private static boolean read(String text, int line, boolean moved, List<Use> uses) {
        for (List<String> words : commands(text)) {
            int i = 0;
            while (i < words.size() && (PREFIXES.contains(words.get(i)) || ASSIGNMENT.matcher(words.get(i)).matches())) i++;
            if (i == words.size()) continue;
            String program = words.get(i).substring(Math.max(words.get(i).lastIndexOf('/'), words.get(i).lastIndexOf('\\')) + 1);
            if (program.equals("cd") || program.equals("pushd") || program.equals("Set-Location")) moved = true;
            else if (!moved && MAVEN.contains(program)) arguments(words.subList(i + 1, words.size()), line, uses);
        }
        return moved;
    }

    // splits at && || ; | and removes quotes and comments
    private static List<List<String>> commands(String text) {
        List<List<String>> commands = new ArrayList<>();
        List<String> words = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
                else
                    word.append(c);
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '#' && word.isEmpty()) {
                break;
            } else if (Character.isWhitespace(c) || ";|&()".indexOf(c) >= 0) {
                if (!word.isEmpty()) words.add(word.toString());
                word.setLength(0);
                if (!Character.isWhitespace(c) && !words.isEmpty()) {
                    commands.add(words);
                    words = new ArrayList<>();
                }
            } else {
                word.append(c);
            }
        }
        if (!word.isEmpty()) words.add(word.toString());
        commands.add(words);
        return commands;
    }

    private static void arguments(List<String> words, int line, List<Use> uses) {
        List<Use> found = new ArrayList<>();
        for (int i = 0; i < words.size(); i++) {
            String word = words.get(i);
            String next = i + 1 < words.size() ? words.get(i + 1) : "";
            // what follows a redirection is a file, not an argument
            if (word.equals("<") || REDIRECTION.matcher(word).matches()) break;
            // -ff, -fae and -fn say what to do after a failure, every other -f names another pom
            if (word.startsWith("--file") || word.startsWith("-f") && !Set.of("-ff", "-fae", "-fn").contains(word)) return;

            if (word.equals("-P") || word.equals("--activate-profiles")) {
                names(Kind.PROFILE, next, line, found);
                i++;
            } else if (word.equals("-pl") || word.equals("--projects")) {
                names(Kind.MODULE, next, line, found);
                i++;
            } else if (word.startsWith("--activate-profiles=") || word.startsWith("--projects=")) {
                Kind kind = word.startsWith("--a") ? Kind.PROFILE : Kind.MODULE;
                names(kind, word.substring(word.indexOf('=') + 1), line, found);
            } else if (word.startsWith("-pl")) {
                names(Kind.MODULE, attached(word, 3), line, found);
            } else if (word.startsWith("-P")) {
                names(Kind.PROFILE, attached(word, 2), line, found);
            } else if (word.startsWith("-Dtest=") || word.startsWith("-Dit.test=")) {
                test(word.substring(word.indexOf('=') + 1), line, found);
            } else if (word.equals("-D") && (next.startsWith("test=") || next.startsWith("it.test="))) {
                test(next.substring(next.indexOf('=') + 1), line, found);
                i++;
            }
        }
        uses.addAll(found);
    }

    private static String attached(String word, int length) {
        String value = word.substring(length);
        return value.startsWith("=") ? value.substring(1) : value;
    }

    private static void names(Kind kind, String value, int line, List<Use> uses) {
        for (String entry : value.split(",")) {
            String name = entry.strip();
            boolean optional = false;
            while (!name.isEmpty() && "!-+?".indexOf(name.charAt(0)) >= 0) {
                optional |= name.charAt(0) == '?';
                name = name.substring(1);
            }
            // placeholders and variables don't match, maven accepts a missing optional name
            if (!optional && (kind == Kind.PROFILE ? NAME : MODULE).matcher(name).matches()) {
                uses.add(new Use(kind, name, line));
            }
        }
    }

    // only one plain class name, a list or a pattern is not checked
    private static void test(String value, int line, List<Use> uses) {
        int method = value.indexOf('#');
        String name = method < 0 ? value : value.substring(0, method);
        if (name.endsWith(".java")) name = name.substring(0, name.length() - 5);
        if (value.contains(",") || !CLASS.matcher(name).matches() || EXAMPLE.matcher(name).matches()) return;
        uses.add(new Use(Kind.TEST, name, line));
    }
}
