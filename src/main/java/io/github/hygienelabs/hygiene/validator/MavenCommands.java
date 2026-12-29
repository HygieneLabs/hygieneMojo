package io.github.hygienelabs.hygiene.validator;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

// finds the profile and module names in the mvn commands of an agent file
final class MavenCommands {

    record Ref(String kind, String name, int line) {
    }

    private static final Set<String> MAVEN = Set.of("mvn", "mvnw", "./mvnw", "mvnw.cmd");

    private MavenCommands() {
    }

    static List<Ref> find(List<String> ls) {
        List<Ref> found = new ArrayList<>();
        StringBuilder command = new StringBuilder();
        boolean inBlock = false;
        boolean changedDirectory = false;
        for (int i = 0; i < ls.size(); i++) {
            String line = ls.get(i).strip();
            if (line.startsWith("```")) {
                inBlock = !inBlock;
                changedDirectory = false;
                continue;
            }
            if (inBlock) {
                if (line.endsWith("\\")) {
                    command.append(line, 0, line.length() - 1).append(' ');
                    continue;
                }
                command.append(line);
                String full = command.toString();
                if (full.startsWith("cd "))
                    changedDirectory = true;
                if (!changedDirectory)
                    parse(full, i + 1, found);
                command.setLength(0);
            } else {
                String[] pieces = line.split("`");
                for (int k = 1; k < pieces.length; k += 2) {
                    if (!pieces[k].startsWith("cd "))
                        parse(pieces[k], i + 1, found);
                }
            }
        }
        return found;
    }

    static void parse(String code, int lineNumber, List<Ref> found) {
        if (code.isBlank())
            return;
        String[] words = code.strip().split("\\s+");
        if (!MAVEN.contains(words[0]))
            return;
        for (String word : words) {
            if (word.equals("-f") || word.equals("--file"))
                return;
        }
        for (int j = 0; j < words.length; j++) {
            boolean isModule = words[j].equals("-pl") || words[j].equals("--projects");
            boolean isProfile = words[j].equals("-P") || words[j].equals("--activate-profiles");
            String value = null;
            if ((isModule || isProfile) && j + 1 < words.length) {
                value = words[j + 1];
            } else if (words[j].startsWith("-P") && words[j].length() > 2) {
                value = words[j].substring(2);
            }
            if (value != null) {
                for (String name : value.split(",")) {
                    if (name.startsWith("?") || name.contains("<") || name.contains("${"))
                        continue;
                    String kind = isModule ? "module" : "profile";
                    found.add(new Ref(kind, name.replaceFirst("^[!+-]", ""), lineNumber));
                }
            }
        }
    }
}