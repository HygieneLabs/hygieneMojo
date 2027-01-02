package io.github.hygienelabs.hygiene.validator;

import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

// which names the build runs: every test run of Surefire, and of Failsafe when it is set up, decides
// on its own, so a class is reported only when no run picks it up
final class TestRuns {

    private static final List<String> SUREFIRE_INCLUDES = List.of(
            "**/Test*.java", "**/*Test.java", "**/*Tests.java", "**/*TestCase.java");
    private static final List<String> FAILSAFE_INCLUDES = List.of(
            "**/IT*.java", "**/*IT.java", "**/*ITCase.java");

    private static final String SUREFIRE = "maven-surefire-plugin";
    private static final String FAILSAFE = "maven-failsafe-plugin";

    private static final String CLASS_SUFFIX = ".class";
    private static final String SOURCE_SUFFIX = ".java";

    private final List<Run> runs;
    private final List<Pattern> failsafePatterns;
    private final boolean failsafe;
    private final boolean readable;

    private TestRuns(List<Run> runs, List<Pattern> failsafePatterns, boolean failsafe, boolean readable) {
        this.runs = runs;
        this.failsafePatterns = failsafePatterns;
        this.failsafe = failsafe;
        this.readable = readable;
    }

    static TestRuns of(MavenProject project) {
        Plugin surefire = plugin(project, SUREFIRE);
        Plugin failsafe = plugin(project, FAILSAFE);

        List<Run> runs = new ArrayList<>();
        // Surefire runs in every build, also when the pom does not declare it
        runs.addAll(runsOf(surefire, SUREFIRE_INCLUDES));
        if (failsafe != null) {
            runs.addAll(runsOf(failsafe, FAILSAFE_INCLUDES));
        }
        boolean readable = true;
        for (Run run : runs) {
            readable = readable && run.readable();
        }
        return new TestRuns(runs, patterns(FAILSAFE_INCLUDES), failsafe != null, readable);
    }

    // false when an include or an exclude uses a form this rule cannot read, such as %regex[...]
    boolean readable() {
        return readable;
    }

    boolean runs(String classPath) {
        for (Run run : runs) {
            if (run.runs(classPath)) return true;
        }
        return false;
    }

    String reason(String classPath) {
        if (matches(failsafePatterns, classPath) && !failsafe) {
            return "its name is one the Failsafe plugin runs, and the build has no Failsafe plugin";
        }
        return "its name matches no include of a test run of Surefire or Failsafe";
    }

    // the plugin itself decides only when it has no executions: maven lists default-test as an
    // execution too, so a pom that changes its includes replaces the default names
    private static List<Run> runsOf(Plugin plugin, List<String> defaultIncludes) {
        List<Run> runs = new ArrayList<>();
        if (plugin == null) {
            runs.add(Run.of(List.of(), List.of(), defaultIncludes));
            return runs;
        }

        List<PluginExecution> executions = plugin.getExecutions();
        if (executions == null || executions.isEmpty()) {
            runs.add(Run.of(includesOf(plugin), excludesOf(plugin), defaultIncludes));
            return runs;
        }

        for (PluginExecution execution : executions) {
            List<String> includes = values(execution.getConfiguration(), "includes", "include");
            List<String> excludes = values(execution.getConfiguration(), "excludes", "exclude");
            runs.add(Run.of(includes.isEmpty() ? includesOf(plugin) : includes,
                    excludes.isEmpty() ? excludesOf(plugin) : excludes,
                    defaultIncludes));
        }
        return runs;
    }

    // one test run: its own includes and excludes, with the default names when it sets none
    static final class Run {

        private final List<Pattern> includes;
        private final List<Pattern> excludes;
        private final boolean readable;

        private Run(List<Pattern> includes, List<Pattern> excludes, boolean readable) {
            this.includes = includes;
            this.excludes = excludes;
            this.readable = readable;
        }

        static Run of(List<String> includes, List<String> excludes, List<String> defaultIncludes) {
            List<String> rawIncludes = includes.isEmpty() ? defaultIncludes : includes;

            // an include that starts with ! takes the class away, and %regex[...] and the other
            // forms cannot be read reliably, so the caller reports nothing at all
            List<String> positive = new ArrayList<>();
            List<String> negative = new ArrayList<>(excludes);
            boolean readable = true;
            for (String raw : rawIncludes) {
                String value = raw.strip();
                if (value.startsWith("!")) {
                    negative.add(value.substring(1));
                } else {
                    positive.add(value);
                }
            }
            for (String value : positive) {
                readable = readable && isReadable(value);
            }
            // only exclusions were given, so every other class runs
            if (positive.isEmpty()) {
                positive.add("**");
            }

            return new Run(patterns(positive), patterns(negative), readable);
        }

        boolean readable() {
            return readable;
        }

        boolean runs(String classPath) {
            return matches(includes, classPath) && !matches(excludes, classPath);
        }
    }

    // a pattern that names neither a source file nor a class file does not say which class it takes
    private static boolean isReadable(String glob) {
        return glob.endsWith(SOURCE_SUFFIX) || glob.endsWith(CLASS_SUFFIX);
    }

    private static boolean matches(List<Pattern> patterns, String classPath) {
        for (Pattern pattern : patterns) {
            if (pattern.matcher(classPath).matches()) return true;
        }
        return false;
    }

    private static List<Pattern> patterns(List<String> globs) {
        List<Pattern> patterns = new ArrayList<>();
        for (String glob : globs) {
            String value = glob.strip();
            // an include without a folder is looked up in every package
            if (!value.startsWith("**/")) {
                value = "**/" + value;
            }
            patterns.add(ant(value));
            // an include of a class file picks the class, so its source file is run as well
            if (value.endsWith(CLASS_SUFFIX)) {
                patterns.add(ant(value.substring(0, value.length() - CLASS_SUFFIX.length()) + SOURCE_SUFFIX));
            }
        }
        return patterns;
    }

    // the includes and excludes are Ant patterns, as in the plugin configuration
    private static Pattern ant(String glob) {
        StringBuilder regex = new StringBuilder();
        int i = 0;
        while (i < glob.length()) {
            if (glob.startsWith("**/", i)) {
                regex.append("(?:[^/]+/)*");
                i += 3;
            } else if (glob.startsWith("**", i)) {
                regex.append(".*");
                i += 2;
            } else if (glob.charAt(i) == '*') {
                regex.append("[^/]*");
                i++;
            } else if (glob.charAt(i) == '?') {
                regex.append("[^/]");
                i++;
            } else {
                regex.append(Pattern.quote(String.valueOf(glob.charAt(i))));
                i++;
            }
        }
        return Pattern.compile(regex.toString());
    }

    private static Plugin plugin(MavenProject project, String artifactId) {
        if (project == null || project.getBuildPlugins() == null) return null;
        for (Plugin plugin : project.getBuildPlugins()) {
            if (artifactId.equals(plugin.getArtifactId())) return plugin;
        }
        return null;
    }

    private static List<String> includesOf(Plugin plugin) {
        return values(plugin == null ? null : plugin.getConfiguration(), "includes", "include");
    }

    private static List<String> excludesOf(Plugin plugin) {
        return values(plugin == null ? null : plugin.getConfiguration(), "excludes", "exclude");
    }

    private static List<String> values(Object configuration, String container, String element) {
        if (!(configuration instanceof Xpp3Dom dom)) return List.of();
        Xpp3Dom child = dom.getChild(container);
        if (child == null) return List.of();
        List<String> values = new ArrayList<>();
        for (Xpp3Dom entry : child.getChildren(element)) {
            String value = entry.getValue();
            if (value == null) continue;
            for (String part : value.split(",")) {
                if (!part.isBlank()) values.add(part.strip());
            }
        }
        return values;
    }
}
