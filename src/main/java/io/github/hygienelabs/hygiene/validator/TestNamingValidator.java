package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reports test classes that the build never runs because of their name. Maven picks test
 * classes by file name, so a class such as {@code PaymentTest1} or a {@code *IT} class without
 * the Failsafe plugin is skipped without a message.
 */
public class TestNamingValidator implements HygieneValidator {

    private static final Set<String> SCANNED_EXTENSIONS = Set.of(".java");

    private static final List<String> SUREFIRE_INCLUDES = List.of(
            "**/Test*.java", "**/*Test.java", "**/*Tests.java", "**/*TestCase.java");
    private static final List<String> FAILSAFE_INCLUDES = List.of(
            "**/IT*.java", "**/*IT.java", "**/*ITCase.java");

    private static final String SUREFIRE = "maven-surefire-plugin";
    private static final String FAILSAFE = "maven-failsafe-plugin";

    // JUnit 5 and JUnit 4 test methods, and the annotations that make a class a test class
    private static final Pattern TEST_METHOD = Pattern.compile(
            "@(?:[\\w$]+\\.)*(?:Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\\b");
    private static final Pattern ABSTRACT_CLASS = Pattern.compile("\\babstract\\b[^;{]*\\bclass\\b");
    private static final Pattern CLASS_DECLARATION = Pattern.compile("\\bclass\\s+\\w+");

    @Override
    public List<Finding> validate(ValidationContext context) {
        if (!context.getConfiguration().isCheckTestNaming()) return List.of();

        Naming naming = Naming.of(context.getProject());
        List<Finding> findings = new ArrayList<>();
        for (File sourceRoot : testSourceRoots(context)) {
            scanTestDirectory(context.getProjectRoot(), sourceRoot, sourceRoot, naming, findings, context);
        }
        return List.copyOf(findings);
    }

    // every module checks its own test folders with its own plugins, so a reactor root does not
    // report the classes of its modules, and a class is not reported twice
    private static List<File> testSourceRoots(ValidationContext context) {
        List<File> roots = new ArrayList<>();
        if (context.getProject() != null && context.getProject().getTestCompileSourceRoots() != null) {
            for (String root : context.getProject().getTestCompileSourceRoots()) {
                File directory = new File(root);
                if (directory.isDirectory()) roots.add(directory);
            }
        }
        if (roots.isEmpty()) {
            File standard = new File(context.getProjectRoot(), "src/test/java");
            if (standard.isDirectory()) roots.add(standard);
        }
        return roots;
    }

    private void scanTestDirectory(File projectRoot, File sourceRoot, File directory, Naming naming,
                                   List<Finding> findings, ValidationContext context) {
        File[] entries = ValidatorFileUtils.listWithoutLinks(directory);
        if (entries == null) return;

        for (File entry : entries) {
            if (entry.isDirectory()) {
                if (ValidatorFileUtils.shouldSkipDirectory(entry, context)) continue;
                scanTestDirectory(projectRoot, sourceRoot, entry, naming, findings, context);
            } else if (ValidatorFileUtils.hasExtension(entry.getName(), SCANNED_EXTENSIONS)) {
                checkFile(projectRoot, sourceRoot, entry, naming, findings);
            }
        }
    }

    private void checkFile(File projectRoot, File sourceRoot, File file, Naming naming, List<Finding> findings) {
        String className = file.getName().substring(0, file.getName().length() - ".java".length());
        String classPath = ValidatorFileUtils.relativePath(sourceRoot, file);
        if (naming.runs(classPath)) return;

        List<String> lines = ValidatorFileUtils.readLinesSilently(file);
        String text = String.join("\n", lines);
        if (!TEST_METHOD.matcher(text).find()) return;
        if (ABSTRACT_CLASS.matcher(text).find()) return;

        findings.add(Finding.of(Severity.WARNING,
                getClass().getSimpleName(),
                "Test class '" + className + "' in " + ValidatorFileUtils.relativePath(projectRoot, file)
                        + " is never run by the build: " + naming.reason(classPath),
                "HM-BLD-004",
                FindingLocation.at(ValidatorFileUtils.relativePath(projectRoot, file), declarationLine(lines))));
    }

    private static int declarationLine(List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            if (CLASS_DECLARATION.matcher(lines.get(i)).find()) return i + 1;
        }
        return 1;
    }

    // which names the build runs: every test run of Surefire, and of Failsafe when it is set up,
    // decides on its own, so a class is reported only when no run picks it up
    static final class Naming {

        private final List<Run> runs;
        private final List<Pattern> failsafePatterns;
        private final boolean failsafe;

        private Naming(List<Run> runs, List<Pattern> failsafePatterns, boolean failsafe) {
            this.runs = runs;
            this.failsafePatterns = failsafePatterns;
            this.failsafe = failsafe;
        }

        static Naming of(MavenProject project) {
            Plugin surefire = plugin(project, SUREFIRE);
            Plugin failsafe = plugin(project, FAILSAFE);

            List<Run> runs = new ArrayList<>();
            // Surefire runs in every build, also when the pom does not declare it
            runs.add(Run.of(includesOf(surefire), excludesOf(surefire), SUREFIRE_INCLUDES));
            runs.addAll(executionRuns(surefire, SUREFIRE_INCLUDES));
            if (failsafe != null) {
                runs.add(Run.of(includesOf(failsafe), excludesOf(failsafe), FAILSAFE_INCLUDES));
                runs.addAll(executionRuns(failsafe, FAILSAFE_INCLUDES));
            }
            return new Naming(runs, patterns(FAILSAFE_INCLUDES), failsafe != null);
        }

        // an execution that sets its own includes or excludes replaces the ones of the plugin for
        // that run, and the other runs keep theirs
        private static List<Run> executionRuns(Plugin plugin, List<String> defaultIncludes) {
            List<Run> runs = new ArrayList<>();
            if (plugin == null || plugin.getExecutions() == null) return runs;
            for (PluginExecution execution : plugin.getExecutions()) {
                List<String> includes = values(execution.getConfiguration(), "includes", "include");
                List<String> excludes = values(execution.getConfiguration(), "excludes", "exclude");
                runs.add(Run.of(includes.isEmpty() ? includesOf(plugin) : includes,
                        excludes.isEmpty() ? excludesOf(plugin) : excludes,
                        defaultIncludes));
            }
            return runs;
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

        // one test run: its own includes and excludes, with the default names when it sets none
        static final class Run {

            private final List<Pattern> includes;
            private final List<Pattern> excludes;

            private Run(List<Pattern> includes, List<Pattern> excludes) {
                this.includes = includes;
                this.excludes = excludes;
            }

            static Run of(List<String> includes, List<String> excludes, List<String> defaultIncludes) {
                return new Run(patterns(includes.isEmpty() ? defaultIncludes : includes), patterns(excludes));
            }

            boolean runs(String classPath) {
                return matches(includes, classPath) && !matches(excludes, classPath);
            }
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
                patterns.add(ant(glob));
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
}
