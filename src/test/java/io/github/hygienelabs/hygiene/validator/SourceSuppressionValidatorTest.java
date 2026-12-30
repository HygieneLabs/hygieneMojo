package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.TestGit;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

class SourceSuppressionValidatorTest {

    @TempDir
    Path root;

    private final SourceSuppressionValidator validator = new SourceSuppressionValidator();

    @Test
    void offUntilAtLeastOneLimitIsConfigured() throws Exception {
        write(root, "src/main/java/shop/Order.java", String.join("\n",
                "package shop;",
                "@SuppressWarnings(\"unchecked\")",
                "class Order {",
                "    void send() { call(); } // NOSONAR",
                "}") + "\n");

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @Test
    void countsEachKindIndependentlyAndIncludesTestSources() throws Exception {
        write(root, "src/main/java/shop/Order.java", String.join("\n",
                "package shop;",
                "@SuppressWarnings(\"unchecked\")",
                "class Order {",
                "    @SuppressWarnings(\"unused\") void convert() {}",
                "    void send() { call(); // NOSONAR",
                "        /* NOSONAR */",
                "    }",
                "}") + "\n");
        write(root, "src/test/java/shop/OrderTest.java", String.join("\n",
                "package shop;",
                "import org.junit.jupiter.api.Disabled;",
                "@Disabled",
                "class OrderTest {",
                "    @Disabled void oldCase() {}",
                "}") + "\n");

        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setSuppressWarningsLimit(1);
        cfg.setNoSonarLimit(1);
        cfg.setDisabledTestsLimit(1);

        assertThat(validator.validate(context(root, cfg))).satisfiesExactly(
                f -> {
                    assertThat(f.ruleId()).isEqualTo("HM-SRC-005");
                    assertThat(f.severity()).isEqualTo(Severity.WARNING);
                    assertThat(f.message()).contains("2 @SuppressWarnings annotations", "limit: 1");
                    assertThat(f.location()).isEqualTo(FindingLocation.at("src/main/java/shop/Order.java", 2));
                },
                f -> {
                    assertThat(f.ruleId()).isEqualTo("HM-SRC-005");
                    assertThat(f.severity()).isEqualTo(Severity.WARNING);
                    assertThat(f.message()).contains("2 NOSONAR comment markers", "limit: 1");
                    assertThat(f.location()).isEqualTo(FindingLocation.at("src/main/java/shop/Order.java", 5));
                },
                f -> {
                    assertThat(f.ruleId()).isEqualTo("HM-SRC-005");
                    assertThat(f.severity()).isEqualTo(Severity.WARNING);
                    assertThat(f.message()).contains("2 @Disabled annotations", "limit: 1");
                    assertThat(f.location()).isEqualTo(FindingLocation.at("src/test/java/shop/OrderTest.java", 3));
                });
    }

    @Test
    void annotationsInCommentsAndStringsAndNosonarOutsideCommentsAreIgnored() throws Exception {
        write(root, "src/main/java/shop/Order.java", String.join("\n",
                "package shop;",
                "// @SuppressWarnings(\"unchecked\") @Disabled",
                "class Order {",
                "    String example = \"@SuppressWarnings @Disabled NOSONAR\";",
                "}") + "\n");

        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setSuppressWarningsLimit(0);
        cfg.setNoSonarLimit(0);
        cfg.setDisabledTestsLimit(0);

        assertThat(validator.validate(context(root, cfg))).isEmpty();
    }

    @Test
    void exactLimitDoesNotWarnAndZeroIsAValidLimit() throws Exception {
        write(root, "src/main/java/shop/Order.java", String.join("\n",
                "package shop;",
                "@SuppressWarnings(\"unchecked\")",
                "class Order {}") + "\n");

        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setSuppressWarningsLimit(1);
        assertThat(validator.validate(context(root, cfg))).isEmpty();

        cfg.setSuppressWarningsLimit(0);
        assertThat(validator.validate(context(root, cfg))).singleElement()
                .satisfies(f -> assertThat(f.message()).contains("1 @SuppressWarnings annotation found (limit: 0)"));
    }

    @Test
    void longTextBlocksAndEscapedTripleQuotesDoNotOverflowOrCountContents() throws Exception {
        String longText = "x".repeat(10_000) + "\\\"\"\" @SuppressWarnings(\"fake\")";
        write(root, "src/main/java/shop/Order.java", String.join("\n",
                "package shop;",
                "class Order {",
                "    String description = \"\"\"",
                "        " + longText,
                "        \"\"\";",
                "    @SuppressWarnings(\"unchecked\")",
                "    void convert() {}",
                "}") + "\n");

        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setSuppressWarningsLimit(0);

        assertThat(validator.validate(context(root, cfg))).singleElement().satisfies(f -> {
            assertThat(f.message()).contains("1 @SuppressWarnings annotation found (limit: 0)");
            assertThat(f.location()).isEqualTo(FindingLocation.at("src/main/java/shop/Order.java", 6));
        });
    }

    @Test
    void baselineCountsOnlyNewMarkers() throws Exception {
        write(root, "src/main/java/shop/Existing.java", String.join("\n",
                "package shop;",
                "@SuppressWarnings(\"unchecked\")",
                "class Existing {}") + "\n");
        TestGit.init(root);
        TestGit.commitAll(root);
        TestGit.git(root, "checkout", "-q", "-b", "feature");
        write(root, "src/main/java/shop/NewCode.java", String.join("\n",
                "package shop;",
                "@SuppressWarnings(\"deprecation\")",
                "class NewCode {}") + "\n");

        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setBaseline(true);
        cfg.setSuppressWarningsLimit(0);

        assertThat(validator.validate(context(root, cfg))).singleElement()
                .satisfies(f -> assertThat(f.message()).contains("1 new @SuppressWarnings annotation found (limit: 0)"));
    }

    @Test
    void countsNosonarInJavaScriptShellPythonAndDockerfiles() throws Exception {
        write(root, "web/app.js", String.join("\n",
                "// NOSONAR legacy",
                "const s = \"// NOSONAR in string\";") + "\n");
        write(root, "scripts/run.sh", "echo ok # NOSONAR shell\n");
        write(root, "tools/check.py", "x = 1  # NOSONAR python\n");
        write(root, "Dockerfile", String.join("\n",
                "# NOSONAR base image",
                "RUN echo \"# NOSONAR in string\"") + "\n");

        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setNoSonarLimit(1);

        assertThat(validator.validate(context(root, cfg))).singleElement().satisfies(f -> {
            assertThat(f.ruleId()).isEqualTo("HM-SRC-005");
            assertThat(f.message()).contains("4 NOSONAR comment markers", "limit: 1");
        });
    }
}
