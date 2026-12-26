package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.project;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

class GitignoreValidatorTest {

    static final String COMPLETE = String.join("\n",
            "target/", ".env", "*.class", "*.log", "*.iml", ".idea/",
            "*.pem", "application-local.properties");

    @TempDir
    Path root;

    private final GitignoreValidator validator = new GitignoreValidator();

    @Test
    void missingGitignoreIsWarning() {
        assertThat(validator.validate(context(root))).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.WARNING);
            assertThat(f.ruleId()).isEqualTo("HM-GOV-003");
            assertThat(f.message()).contains(".gitignore not found");
        });
    }

    @Test
    void completeGitignorePasses() throws Exception {
        write(root, ".gitignore", COMPLETE);

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @Test
    void missingTargetIsWarning() throws Exception {
        write(root, ".gitignore", COMPLETE.replace("target/\n", ""));

        assertThat(validator.validate(context(root))).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.WARNING);
            assertThat(f.message()).contains("target");
            assertThat(f.location().filePath()).isEqualTo(".gitignore");
        });
    }

    @Test
    void leadingSlashAndDotSlashAreAccepted() throws Exception {
        write(root, ".gitignore", COMPLETE.replace("target/", "/target/").replace(".idea/", "./.idea"));

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @Test
    void anyPatternWithTheSameEffectIsAccepted() throws Exception {
        write(root, ".gitignore", String.join("\n", "**/target/", ".env*", "*.class", "*.log*", "/*.iml",
                ".idea/*", "!.idea/codeStyles", "*.key", "application-local.*"));

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @Test
    void patternThatIsTakenBackDoesNotCount() throws Exception {
        write(root, ".gitignore", COMPLETE + "\n!.env\n");

        assertThat(validator.validate(context(root))).singleElement()
                .satisfies(f -> assertThat(f.message()).contains(".env files"));
    }

    @Test
    void commentedOutPatternDoesNotCount() throws Exception {
        write(root, ".gitignore", COMPLETE.replace("*.log", "# *.log"));

        assertThat(validator.validate(context(root)))
                .singleElement()
                .satisfies(f -> assertThat(f.message()).contains("*.log"));
    }

    @Test
    void recommendedPatternsAreInfoOnly() throws Exception {
        write(root, ".gitignore", COMPLETE.replace("*.pem\n", ""));

        assertThat(validator.validate(context(root)))
                .extracting(Finding::severity)
                .containsExactly(Severity.INFO);
    }

    @Test
    void configuredPatternWithALeadingSlashMatchesTheEntry() throws Exception {
        write(root, ".gitignore", COMPLETE + "\n/build/\n");
        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setAdditionalRequiredGitignorePatterns(List.of("/build/"));

        assertThat(validator.validate(context(root, cfg))).isEmpty();
    }

    @Test
    void configuredPatternWithALeadingSlashMatchesTheEntryWithoutIt() throws Exception {
        write(root, ".gitignore", COMPLETE + "\nbuild/\n");
        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setAdditionalRequiredGitignorePatterns(List.of("/build/"));

        assertThat(validator.validate(context(root, cfg))).isEmpty();
    }

    @Test
    void missingConfiguredPatternIsReportedAsItWasWritten() throws Exception {
        write(root, ".gitignore", COMPLETE);
        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setAdditionalRequiredGitignorePatterns(List.of("/build/"));

        assertThat(validator.validate(context(root, cfg))).singleElement()
                .satisfies(f -> assertThat(f.message()).contains("'/build/'"));
    }

    @Test
    void customRequiredPatternIsChecked() throws Exception {
        write(root, ".gitignore", COMPLETE);
        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setAdditionalRequiredGitignorePatterns(List.of("*.tfstate"));

        assertThat(validator.validate(context(root, cfg))).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.WARNING);
            assertThat(f.message()).contains("*.tfstate");
        });
    }

    @Test
    void githubMavenTemplateOnlyWarnsOnMissingEnv() throws Exception {
        String githubMavenTemplate = String.join("\n",
                "target/",
                "pom.xml.tag",
                "pom.xml.releaseBackup",
                "pom.xml.versionsBackup",
                "pom.xml.next",
                "release.properties",
                "dependency-reduced-pom.xml",
                "buildNumber.properties",
                ".mvn/timing.properties",
                ".mvn/wrapper/maven-wrapper.jar");
        write(root, ".gitignore", githubMavenTemplate);

        List<Finding> findings = validator.validate(context(root));

        assertThat(findings)
                .filteredOn(f -> f.severity() == Severity.WARNING)
                .singleElement()
                .satisfies(f -> assertThat(f.message()).contains(".env files"));
        assertThat(findings)
                .extracting(Finding::message)
                .noneMatch(msg -> msg.contains("*.class"));
        assertThat(findings)
                .filteredOn(f -> f.severity() == Severity.INFO)
                .isNotEmpty();
    }

    @Test
    void classFilesAreCoveredWhenTargetIsIgnored() throws Exception {
        write(root, ".gitignore", COMPLETE.replace("*.class\n", ""));

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @Test
    void classFilesAreInfoWhenNeitherTargetNorClassIsIgnored() throws Exception {
        write(root, ".gitignore", COMPLETE.replace("target/\n", "").replace("*.class\n", ""));

        List<Finding> findings = validator.validate(context(root));

        assertThat(findings)
                .filteredOn(f -> f.severity() == Severity.WARNING)
                .singleElement()
                .satisfies(f -> assertThat(f.message()).contains("target"));
        assertThat(findings)
                .filteredOn(f -> f.severity() == Severity.INFO)
                .singleElement()
                .satisfies(f -> assertThat(f.message()).contains("*.class"));
    }

    @Test
    void logAndIntellijPatternsAreInfoOnly() throws Exception {
        write(root, ".gitignore", COMPLETE
                .replace("*.log\n", "")
                .replace("*.iml\n", "")
                .replace(".idea/\n", ""));

        assertThat(validator.validate(context(root)))
                .hasSize(3)
                .allSatisfy(f -> assertThat(f.severity()).isEqualTo(Severity.INFO));
    }

    @Test
    void targetOfTheRootOnlyDoesNotCoverModules() throws Exception {
        write(root, ".gitignore", COMPLETE.replace("target/", "/target/"));

        assertThat(validator.validate(reactor("b/c", "a"))).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.WARNING);
            assertThat(f.message()).contains("Maven build output (target) in the modules: a, b/c.", "target/");
            assertThat(f.location().filePath()).isEqualTo(".gitignore");
        });
    }

    @Test
    void targetInEveryFolderCoversModules() throws Exception {
        write(root, ".gitignore", COMPLETE);

        assertThat(validator.validate(reactor("a", "b/c"))).isEmpty();
    }

    @Test
    void onlyTheModulesThatAreNotCoveredAreNamed() throws Exception {
        write(root, ".gitignore", COMPLETE.replace("target/", "/target/\n/a/target/"));

        assertThat(validator.validate(reactor("a", "b"))).singleElement()
                .satisfies(f -> assertThat(f.message()).contains("in the modules: b."));
    }

    @Test
    void gitignoreOfAModuleOrOfAFolderAboveItCounts() throws Exception {
        write(root, ".gitignore", COMPLETE.replace("target/", "/target/"));
        write(root, "a/.gitignore", "/target/\n");
        write(root, "b/.gitignore", "/c/target/\n");

        assertThat(validator.validate(reactor("a", "b/c"))).isEmpty();
    }

    @Test
    void moduleOutsideTheRootIsNotChecked() throws Exception {
        write(root, "parent/.gitignore", COMPLETE.replace("target/", "/target/"));
        MavenProject parent = project(root.resolve("parent"));

        ValidationContext context = ValidationContext.builder()
                .project(parent)
                .reactorProjects(List.of(parent, project(root.resolve("sibling"))))
                .build();

        assertThat(validator.validate(context)).isEmpty();
    }

    @Test
    void targetThatIsMissingEverywhereIsReportedOnce() throws Exception {
        write(root, ".gitignore", COMPLETE.replace("target/\n", ""));

        assertThat(validator.validate(reactor("a"))).singleElement()
                .satisfies(f -> assertThat(f.message()).doesNotContain("in the modules"));
    }

    private ValidationContext reactor(String... modules) {
        MavenProject parent = project(root);
        List<MavenProject> projects = new ArrayList<>(List.of(parent));
        for (String module : modules) projects.add(project(root.resolve(module)));
        return ValidationContext.builder().project(parent).reactorProjects(projects).build();
    }
}
