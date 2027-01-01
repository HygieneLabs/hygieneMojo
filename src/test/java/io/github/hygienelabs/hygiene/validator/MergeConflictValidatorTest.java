package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.util.List;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

class MergeConflictValidatorTest {

    // built at runtime so this file never contains literal markers
    static final String OURS = "<".repeat(7);
    static final String SEP = "=".repeat(7);
    static final String THEIRS = ">".repeat(7);

    static String conflict() {
        return String.join("\n",
                "class A {",
                OURS + " HEAD",
                "  int x = 1;",
                SEP,
                "  int x = 2;",
                THEIRS + " feature",
                "}");
    }

    @TempDir
    Path root;

    private final MergeConflictValidator validator = new MergeConflictValidator();

    @Test
    void cleanFilePasses() throws Exception {
        write(root, "src/main/java/A.java", "class A {}");

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @Test
    void conflictBlockReportsEachMarkerLine() throws Exception {
        write(root, "src/main/java/A.java", conflict());

        List<Finding> findings = validator.validate(context(root));

        assertThat(findings).hasSize(3).allSatisfy(f -> {
            assertThat(f.severity()).isEqualTo(Severity.ERROR);
            assertThat(f.ruleId()).isEqualTo("HM-SRC-001");
        });
        assertThat(findings).extracting(Finding::location).containsExactly(
                FindingLocation.at("src/main/java/A.java", 2),
                FindingLocation.at("src/main/java/A.java", 4),
                FindingLocation.at("src/main/java/A.java", 6));
    }

    @Test
    void xmlAndMarkdownAreScanned() throws Exception {
        write(root, "pom.xml", conflict());
        write(root, "docs/notes.md", conflict());

        assertThat(validator.validate(context(root))).hasSize(6);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "web/app.js", "web/app.ts", "web/style.css", "script.py", "build.gradle",
            "build.gradle.kts", "run.sh", "config.toml", "docker/Dockerfile", "web/App.tsx", "server/main.go",
            "Jenkinsfile", "Makefile", ".env.example", ".gitattributes", ".github/CODEOWNERS", "docs/readme.adoc", "docs/readme.rst"
    })
    void scansAdditionalFileTypesByDefault(String path) throws Exception {
        write(root, path, conflict());

        assertThat(validator.validate(context(root))).hasSize(3);
    }

    @Test
    void binaryExtensionsAreNotScanned() throws Exception {
        write(root, "img/logo.png", conflict());

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @Test
    void targetDirectoryIsSkipped() throws Exception {
        write(root, "target/generated/A.java", conflict());

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"README.md", "README.adoc", "README.rst"})
    void headingUnderlineIsNotAConflict(String path) throws Exception {
        write(root, path, "Install\n" + SEP + "\n\nrun mvn install\n");

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @Test
    void longSeparatorLinesAreNotConflicts() throws Exception {
        write(root, "app.properties", "=".repeat(40) + "\nkey=value\n");

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @Test
    void diff3BaseMarkerIsReported() throws Exception {
        write(root, "A.java", String.join("\n", OURS + " HEAD", "a", "|".repeat(7) + " base", "b", SEP, "c", THEIRS + " x"));

        assertThat(validator.validate(context(root))).hasSize(4);
    }

    @Test
    void strayClosingMarkerIsReported() throws Exception {
        write(root, "A.java", "class A {}\n" + THEIRS + " feature\n");

        assertThat(validator.validate(context(root))).hasSize(1);
    }

    @Test
    void eightCharacterRunIsNotAMarker() throws Exception {
        write(root, "notes.txt", "<".repeat(8) + "\n" + ">".repeat(8) + "\n");

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @Test
    void messageUsesPathFromProjectFolder() throws Exception {
        write(root, "src/main/java/A.java", conflict());

        assertThat(validator.validate(context(root)))
                .isNotEmpty()
                .allSatisfy(f -> assertThat(f.message())
                        .contains("src/main/java/A.java")
                        .doesNotContain(root.toString()));
    }
}
