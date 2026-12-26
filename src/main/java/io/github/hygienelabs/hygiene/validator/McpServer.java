package io.github.hygienelabs.hygiene.validator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// works out what the command of an mcp server downloads when it starts
final class McpServer {

    private static final Pattern NPM_VERSION = Pattern.compile(".+@\\d+\\.\\d+\\.\\d+(?:-[0-9A-Za-z.-]+)?(?:\\+[0-9A-Za-z.-]+)?");
    private static final Pattern PYTHON_VERSION = Pattern.compile(".+(?:==|@)\\d[^*,]*");
    private static final Pattern GIT_COMMIT = Pattern.compile(".*[#@][0-9a-f]{40}");
    private static final Pattern IMAGE_VERSION = Pattern.compile(".*(?:@sha256:[0-9a-f]{64}|:(?!latest)(?=[^:/]*\\d)[^:/]+)");

    // https:acme.com and https:/acme.com work in npm and uv as well
    private static final Pattern ADDRESS = Pattern.compile(
            "(.*?(?:://|\\bhttps?:[/\\\\]*))(?:[^/?#]*@)?([\\w.-]*).*", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    // github:user:password@acme/mcp for example. an alias such as x@npm:y@latest is harmless
    private static final Pattern MAYBE_PASSWORD = Pattern.compile("(?<!npm):.*@", Pattern.DOTALL);

    private static final Set<String> NPM_OPTIONS = Set.of("-c", "--call", "--registry", "--cache", "-w", "--workspace");
    private static final Set<String> PYTHON_OPTIONS = Set.of(
            "-p", "--python", "--with", "--index-url", "-i", "--extra-index-url", "--index", "--default-index",
            "--refresh-package", "--pip-args", "--directory");
    private static final Set<String> CONTAINER_OPTIONS = Set.of(
            "-v", "--volume", "--mount", "-e", "--env", "--env-file", "-p", "--publish", "--name", "--network", "--net",
            "-w", "--workdir", "-u", "--user", "--entrypoint", "--platform", "-l", "--label", "--add-host", "-m",
            "--memory", "--cpus", "--gpus", "--pull", "-h", "--hostname", "--dns", "--tmpfs", "--cap-add", "--cap-drop",
            "--security-opt", "--restart", "--log-driver");

    private McpServer() {}

    // the package or image that has no fixed version, null when there is none
    static String unpinned(String command, List<String> args) {
        List<String> words = new ArrayList<>(List.of(command.strip().split("\\s+")));
        words.addAll(args);
        words.set(0, program(words.get(0)));
        // cmd /c npx on windows, and sh -c "npx ..." hide the real command, so unwrap in a loop
        while (!words.isEmpty()) {
            String first = words.get(0);
            if (first.equals("cmd") && words.size() > 2) {
                words = new ArrayList<>(words.subList(2, words.size()));
            } else if (Set.of("sh", "bash", "zsh", "dash").contains(first)) {
                int flag = -1;
                for (int i = 1; i < words.size(); i++) {
                    if (words.get(i).matches("-[a-z]*c[a-z]*")) {
                        flag = i;
                        break;
                    }
                }
                if (flag < 0 || flag + 1 >= words.size()) {
                    break;
                }
                String script = words.get(flag + 1);
                for (String separator : List.of(";", "&&", "||", "|")) {
                    int cut = script.indexOf(separator);
                    if (cut >= 0) {
                        script = script.substring(0, cut);
                    }
                }
                words = new ArrayList<>();
                for (String token : script.replace((char) 9, ' ').split(" ")) {
                    String word = token;
                    while (!word.isEmpty() && (word.charAt(0) == 34 || word.charAt(0) == 39)) {
                        word = word.substring(1);
                    }
                    while (!word.isEmpty()
                            && (word.charAt(word.length() - 1) == 34
                                    || word.charAt(word.length() - 1) == 39)) {
                        word = word.substring(0, word.length() - 1);
                    }
                    if (!word.isEmpty()) {
                        words.add(word);
                    }
                }
                while (!words.isEmpty() && words.get(0).matches("[A-Za-z_][A-Za-z0-9_]*=.*")) {
                    words.remove(0);
                }
                if (!words.isEmpty() && words.get(0).equals("exec")) {
                    words.remove(0);
                }
                if (words.isEmpty()) {
                    break;
                }
            } else {
                break;
            }
            words.set(0, program(words.get(0)));
        }
        if (words.isEmpty()) {
            return null;
        }
        String spec;
        Pattern pinned;
        if (starts(words, "npx") || starts(words, "bunx")) {
            spec = target(words, 1, NPM_OPTIONS, Set.of("-p", "--package"));
            pinned = NPM_VERSION;
        } else if (starts(words, "npm", "exec") || starts(words, "npm", "x") || starts(words, "pnpm", "dlx")
                || starts(words, "yarn", "dlx") || starts(words, "bun", "x")) {
            spec = target(words, 2, NPM_OPTIONS, Set.of("-p", "--package"));
            pinned = NPM_VERSION;
        } else if (starts(words, "uvx")) {
            spec = target(words, 1, PYTHON_OPTIONS, Set.of("--from"));
            pinned = PYTHON_VERSION;
        } else if (starts(words, "uv", "tool", "run")) {
            spec = target(words, 3, PYTHON_OPTIONS, Set.of("--from"));
            pinned = PYTHON_VERSION;
        } else if (starts(words, "pipx", "run")) {
            spec = target(words, 2, PYTHON_OPTIONS, Set.of("--spec"));
            pinned = PYTHON_VERSION;
        } else if (starts(words, "docker", "container", "run")
                || starts(words, "podman", "container", "run")) {
            spec = target(words, 3, CONTAINER_OPTIONS, Set.of());
            pinned = IMAGE_VERSION;
        } else if (starts(words, "docker", "run") || starts(words, "podman", "run")) {
            spec = target(words, 2, CONTAINER_OPTIONS, Set.of());
            pinned = IMAGE_VERSION;
        } else {
            return null;
        }
        if (spec == null || isLocal(spec) || spec.contains("${")) return null;
        return pinned.matcher(spec).matches() || GIT_COMMIT.matcher(spec).matches() ? null : spec;
    }

    // an address can hold a password, in front of the host, in the path or in the query
    static String printable(String spec) {
        Matcher address = ADDRESS.matcher(spec);
        boolean found = address.matches();
        // a mistyped address can have the password in front of the https://
        if (MAYBE_PASSWORD.matcher(found ? address.group(1) : spec).find()) return "an address";
        return found ? address.group(1) + address.group(2) + "/..." : spec;
    }

    private static String program(String command) {
        String name = command.substring(Math.max(command.lastIndexOf('/'), command.lastIndexOf('\\')) + 1);
        return name.toLowerCase(Locale.ROOT).replaceFirst("\\.(cmd|exe|bat)$", "");
    }

    private static boolean starts(List<String> words, String... expected) {
        return words.size() > expected.length && words.subList(0, expected.length).equals(List.of(expected));
    }

    // the first word that is no option, unless an option names the package. withValue options take the next word
    private static String target(List<String> words, int from, Set<String> withValue, Set<String> naming) {
        for (int i = from; i < words.size(); i++) {
            String word = words.get(i);
            int equals = word.indexOf('=');
            if (naming.contains(word)) return i + 1 < words.size() ? words.get(i + 1) : null;
            if (equals > 0 && naming.contains(word.substring(0, equals))) return word.substring(equals + 1);
            if (withValue.contains(word)) {
                i++;
            } else if (!word.startsWith("-")) {
                return word;
            }
        }
        return null;
    }

    private static boolean isLocal(String spec) {
        return spec.startsWith(".") || spec.startsWith("/") || spec.startsWith("~") || spec.startsWith("file:");
    }
}
