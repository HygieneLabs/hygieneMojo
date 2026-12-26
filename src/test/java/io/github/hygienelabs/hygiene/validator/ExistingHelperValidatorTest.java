package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.TestGit;
import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import org.apache.maven.model.DependencyManagement;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static io.github.hygienelabs.hygiene.TestProjects.dependency;
import static io.github.hygienelabs.hygiene.TestProjects.project;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

class ExistingHelperValidatorTest {

    private static final String FILE = "src/main/java/shop/Texts.java";
    private static final String IS_BLANK = "    static boolean isBlank(String s) { return s == null; }\n";

    @TempDir
    Path root;
    @TempDir
    Path repository;

    private final HygieneConfiguration cfg = new HygieneConfiguration();
    private MavenProject project;

    @BeforeEach
    void branch() throws Exception {
        cfg.setCheckExistingHelpers(true);
        project = project(root);
        project.addCompileSourceRoot(root.resolve("src/main/java").toString());
        project.getModel().addDependency(dependency("org.apache.commons", "commons-lang3", "3.17.0"));
        library("org/apache/commons/commons-lang3/3.17.0/commons-lang3-3.17.0.jar", "org.apache.commons.lang3", "isBlank");

        TestGit.init(root);
        write(root, FILE, "class Texts {\n    static boolean isEmpty(String s) { return s == null; }\n}\n");
        TestGit.commitAll(root);
        TestGit.git(root, "switch", "-q", "-c", "feature");
    }

    // each method takes a CharSequence, as in commons-lang3
    private void library(String jar, String group, String... methods) throws Exception {
        StringBuilder code = new StringBuilder("package " + group + "; public class StringUtils {");
        for (String method : methods) code.append("public static boolean ").append(method).append("(CharSequence s) { return true; }");
        LibraryHelpersTest.library(repository.resolve(jar), Map.of("StringUtils.java", code + "}"));
    }

    private List<Finding> run() {
        return run(List.of(project));
    }

    private List<Finding> run(List<MavenProject> reactor) {
        return new ExistingHelperValidator().validate(ValidationContext.builder()
                .project(project).configuration(cfg).reactorProjects(reactor).localRepositoryDir(repository.toFile()).build());
    }

    @Test
    void aNewMethodThatTheLibraryHasIsReported() throws Exception {
        write(root, FILE, "class Texts {\n    static boolean isEmpty(String s) { return s == null; }\n" + IS_BLANK + "}\n");

        assertThat(run()).singleElement().satisfies(finding -> {
            assertThat(finding.severity()).isEqualTo(Severity.INFO);
            assertThat(finding.ruleId()).isEqualTo("HM-SRC-006");
            assertThat(finding.message()).isEqualTo("isBlank(String) at " + FILE + ":3 is also in commons-lang3 3.17.0: "
                    + "StringUtils.isBlank(CharSequence). If it does the same, use that one.");
            assertThat(finding.location().filePath()).isEqualTo(FILE);
            assertThat(finding.location().startLine()).isEqualTo(3);
        });
    }

    @Test
    void aNewFileCountsEvenBeforeItIsCommitted() throws Exception {
        write(root, "src/main/java/shop/More.java", "class More {\n" + IS_BLANK + "}\n");

        assertThat(run()).singleElement().satisfies(finding -> assertThat(finding.location().filePath()).endsWith("More.java"));
    }

    @Test
    void codeThatIsAlreadyOnTheBranchIsLeftAlone() throws Exception {
        library("org/apache/commons/commons-lang3/3.17.0/commons-lang3-3.17.0.jar", "org.apache.commons.lang3", "isEmpty");
        write(root, FILE, "class Texts {\n    static boolean isEmpty(String s) { return s == null; }\n" + IS_BLANK + "}\n");

        assertThat(run()).isEmpty();
    }

    @Test
    void onlyMainSourcesAreChecked() throws Exception {
        write(root, "src/test/java/shop/More.java", "class More {\n" + IS_BLANK + "}\n");
        write(root, "examples/More.java", "class More {\n" + IS_BLANK + "}\n");

        assertThat(run()).isEmpty();
    }

    @Test
    void aMethodThatCallsTheLibraryIsNoCopy() throws Exception {
        write(root, FILE, "import org.apache.commons.lang3.StringUtils;\nclass Texts {\n"
                + "    static boolean isBlank(String s) { return StringUtils.isBlank(s); }\n}\n");

        assertThat(run()).isEmpty();
    }

    @Test
    void oneHintIsEnoughWhenSeveralLibrariesHaveIt() throws Exception {
        project.getModel().addDependency(dependency("org.springframework", "spring-core", "6.2.0"));
        library("org/springframework/spring-core/6.2.0/spring-core-6.2.0.jar", "org.springframework.util", "isBlank");
        write(root, FILE, "class Texts {\n" + IS_BLANK + "}\n");

        assertThat(run()).singleElement().satisfies(finding -> assertThat(finding.message()).contains("commons-lang3"));
    }

    @Test
    void aSpringStarterBringsSpringCore() throws Exception {
        project.getModel().setDependencies(List.of(dependency("org.springframework.boot", "spring-boot-starter-web", "3.5.0")));
        library("org/springframework/spring-core/6.2.0/spring-core-6.2.0.jar", "org.springframework.util", "hasText");
        write(root, FILE, "class Texts {\n    static boolean hasText(String s) { return s != null; }\n}\n");
        assertThat(run()).isEmpty();

        project.getModel().setDependencyManagement(new DependencyManagement());
        project.getDependencyManagement().addDependency(dependency("org.springframework", "spring-core", "6.2.0"));
        assertThat(run()).singleElement().satisfies(finding -> assertThat(finding.message()).contains("spring-core 6.2.0: StringUtils.hasText"));
    }

    @Test
    void librariesForTestsAndUnknownOnesAreNotSuggested() throws Exception {
        write(root, FILE, "class Texts {\n" + IS_BLANK + "}\n");
        project.getModel().setDependencies(List.of(
                dependency("org.apache.commons", "commons-lang3", "3.17.0", "test"), dependency("com.example", "texts", "1.0.0")));

        assertThat(run()).isEmpty();
    }

    @Test
    void doesNothingUnlessEnabled() throws Exception {
        write(root, FILE, "class Texts {\n" + IS_BLANK + "}\n");
        cfg.setCheckExistingHelpers(false);

        assertThat(run()).isEmpty();
    }

    @Test
    void aMissingLibraryIsNoProblemWithoutNewMethods() throws Exception {
        project.getModel().addDependency(dependency("com.google.guava", "guava", "33.0.0-jre"));

        assertThat(run()).isEmpty();
    }

    // git needs seconds for a large difference, and a build can have hundreds of modules
    @Test
    void theModulesAskGitOnlyOnce() throws Exception {
        MavenProject first = project;
        write(root, "a/src/main/java/A.java", "class A {\n" + IS_BLANK + "}\n");
        write(root, "b/src/main/java/B.java", "class B {\n" + IS_BLANK + "}\n");
        assertThat(run()).isEmpty();

        // no other answer than the first one is possible now
        TestGit.git(root, "branch", "-q", "-m", "main", "gone");
        for (String module : List.of("a", "b")) {
            project = project(root.resolve(module));
            project.setExecutionRoot(false);
            project.addCompileSourceRoot(root.resolve(module + "/src/main/java").toString());
            project.getModel().addDependency(dependency("org.apache.commons", "commons-lang3", "3.17.0"));

            assertThat(run(List.of(first, project))).singleElement()
                    .satisfies(finding -> assertThat(finding.location().filePath()).isEqualTo("src/main/java/" + module.toUpperCase() + ".java"));
        }
    }

    @Test
    void saysWhenItCannotCompare() throws Exception {
        Path jar = repository.resolve("org/apache/commons/commons-lang3/3.17.0/commons-lang3-3.17.0.jar");
        Files.delete(jar);
        write(root, FILE, "class Texts {\n" + IS_BLANK + "}\n");
        project.getModel().addDependency(dependency("com.google.guava", "guava", "33.0.0-jre"));
        assertNotCompared("not in the local repository yet: commons-lang3 3.17.0, guava 33.0.0-jre. Run the check in a later phase");

        project.getModel().getDependencies().remove(1);
        Files.writeString(jar, "not a jar");
        assertNotCompared("commons-lang3-3.17.0.jar could not be read");

        cfg.setBaselineBranch("no-such-branch");
        assertNotCompared("git could not compare with 'no-such-branch'");
    }

    private void assertNotCompared(String reason) {
        assertThat(run()).singleElement().satisfies(finding -> {
            assertThat(finding.severity()).isEqualTo(Severity.INFO);
            assertThat(finding.message()).startsWith("New methods were not compared").contains(reason);
            assertThat(finding.location()).isNull();
        });
    }
}
