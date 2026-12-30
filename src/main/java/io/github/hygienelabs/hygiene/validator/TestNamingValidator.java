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

    // which names the build runs: the includes and excludes of Surefire, and of Failsafe when it is set up
    static final class Naming {

        private final List<Pattern> includes;
        private final List<Pattern> excludes;
        private final List<Pattern> failsafeIncludes;
        private final List<Pattern> failsafeExcludes;
        private final boolean failsafe;

        private Naming(List<Pattern> includes, List<Pattern> excludes,
                       List<Pattern> failsafeIncludes, List<Pattern> failsafeExcludes, boolean failsafe) {
            this.includes = includes;
            this.excludes = excludes;
            this.failsafeIncludes = failsafeIncludes;
            this.failsafeExcludes = failsafeExcludes;
            this.failsafe = failsafe;
        }

        static Naming of(MavenProject project) {
            Plugin surefire = plugin(project, SUREFIRE);
            Plugin failsafe = plugin(project, FAILSAFE);
            return new Naming(
                    patterns(includesOf(surefire, SUREFIRE_INCLUDES)),
                    patterns(excludesOf(surefire)),
                    patterns(includesOf(failsafe, FAILSAFE_INCLUDES)),
                    patterns(excludesOf(failsafe)),
                    failsafe != null);
        }

        boolean runs(String classPath) {
            if (matches(includes, classPath) && !matches(excludes, classPath)) return true;
            return failsafe && matches(failsafeIncludes, classPath) && !matches(failsafeExcludes, classPath);
        }

        String reason(String classPath) {
            if (matches(failsafeIncludes, classPath) && !failsafe) {
                return "its name is one the Failsafe plugin runs, and the build has no Failsafe plugin";
            }
            return "its name matches no include of Surefire and none of Failsafe";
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

        private static List<String> includesOf(Plugin plugin, List<String> defaults) {
            List<String> configured = values(plugin, "includes", "include");
            return configured.isEmpty() ? defaults : configured;
        }

        private static List<String> excludesOf(Plugin plugin) {
            return values(plugin, "excludes", "exclude");
        }

        // the plugin's own configuration and the configuration of each execution, because a second
        // test run or the Failsafe setup often keeps its includes there
        private static List<String> values(Plugin plugin, String container, String element) {
            if (plugin == null) return List.of();
            List<String> values = new ArrayList<>(values(plugin.getConfiguration(), container, element));
            if (plugin.getExecutions() != null) {
                for (PluginExecution execution : plugin.getExecutions()) {
                    values.addAll(values(execution.getConfiguration(), container, element));
                }
            }
            return values;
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
