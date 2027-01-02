package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import org.apache.maven.project.MavenProject;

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

    // JUnit 5 and JUnit 4 test methods, and the annotations that make a class a test class
    private static final Pattern TEST_METHOD = Pattern.compile(
            "@(?:[\\w$]+\\.)*(?:Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\\b");
    // the outermost type of the file: only a class of its own that is not abstract can be a test
    private static final Pattern TYPE_DECLARATION = Pattern.compile(
            "(@interface|\\bclass\\b|\\binterface\\b|\\benum\\b)\\s+(\\w+)");
    private static final String CLASS = "class";

    @Override
    public List<Finding> validate(ValidationContext context) {
        if (!context.getConfiguration().isCheckTestNaming()) return List.of();

        TestRuns testRuns = TestRuns.of(context.getProject());
        // an include we cannot read, such as %regex[...], tells us nothing about what runs
        if (!testRuns.readable()) return List.of();

        List<Finding> findings = new ArrayList<>();
        for (File sourceRoot : testSourceRoots(context)) {
            scanTestDirectory(context.getProjectRoot(), sourceRoot, sourceRoot, testRuns, findings, context);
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

    private void scanTestDirectory(File projectRoot, File sourceRoot, File directory, TestRuns testRuns,
                                   List<Finding> findings, ValidationContext context) {
        File[] entries = ValidatorFileUtils.listWithoutLinks(directory);
        if (entries == null) return;

        for (File entry : entries) {
            if (entry.isDirectory()) {
                if (ValidatorFileUtils.shouldSkipDirectory(entry, context)) continue;
                scanTestDirectory(projectRoot, sourceRoot, entry, testRuns, findings, context);
            } else if (ValidatorFileUtils.hasExtension(entry.getName(), SCANNED_EXTENSIONS)) {
                checkFile(projectRoot, sourceRoot, entry, testRuns, findings);
            }
        }
    }

    private void checkFile(File projectRoot, File sourceRoot, File file, TestRuns testRuns, List<Finding> findings) {
        String className = file.getName().substring(0, file.getName().length() - ".java".length());
        String classPath = ValidatorFileUtils.relativePath(sourceRoot, file);
        if (testRuns.runs(classPath)) return;

        List<String> lines = ValidatorFileUtils.readLinesSilently(file);
        // a test method in a comment or in a string does not make a class a test class
        String code = SourceSuppressionValidator.blankNonCode(String.join("\n", lines));
        if (!TEST_METHOD.matcher(code).find()) return;

        Declaration declaration = Declaration.of(code);
        if (declaration == null || !declaration.isTestClass()) return;

        findings.add(Finding.of(Severity.WARNING,
                getClass().getSimpleName(),
                "Test class '" + className + "' in " + ValidatorFileUtils.relativePath(projectRoot, file)
                        + " is never run by the build: " + testRuns.reason(classPath),
                "HM-BLD-004",
                FindingLocation.at(ValidatorFileUtils.relativePath(projectRoot, file), declaration.line())));
    }

    // the outermost type of the file and the modifiers in front of it
    private record Declaration(String kind, String name, boolean abstractClass, int line) {

        static Declaration of(String code) {
            Matcher matcher = TYPE_DECLARATION.matcher(code);
            if (!matcher.find()) return null;

            int start = matcher.start();
            int boundary = Math.max(code.lastIndexOf(';', start),
                    Math.max(code.lastIndexOf('}', start), code.lastIndexOf('{', start)));
            String modifiers = code.substring(boundary + 1, start);

            return new Declaration(matcher.group(1).strip(), matcher.group(2),
                    modifiers.contains("abstract"), lineOf(code, start));
        }

        // an interface, an enum and an annotation are not test classes, and an abstract class runs nothing
        boolean isTestClass() {
            return CLASS.equals(kind) && !abstractClass;
        }

        private static int lineOf(String code, int position) {
            int line = 1;
            for (int i = 0; i < position; i++) {
                if (code.charAt(i) == '\n') line++;
            }
            return line;
        }
    }
}
