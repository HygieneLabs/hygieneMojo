package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

class SystemOutValidatorTest {

    @TempDir
    Path root;

    private final SystemOutValidator validator = new SystemOutValidator();

    private static HygieneConfiguration enabled() {
        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setCheckSystemOut(true);
        return cfg;
    }

    @Test
    void offByDefault() throws Exception {
        write(root, "src/main/java/A.java", "class A { void f() { System.out.println(1); } }");

        assertThat(validator.validate(context(root))).isEmpty();
        assertThat(validator.validate(context(root, enabled()))).hasSize(1);
    }

    @Test
    void cleanSourcePasses() throws Exception {
        write(root, "src/main/java/A.java", "class A { void f() { log.info(\"hi\"); } }");

        assertThat(validator.validate(context(root, enabled()))).isEmpty();
    }

    @Test
    void printStackTraceIsReported() throws Exception {
        write(root, "src/main/java/A.java", "class A { void f(Exception e) {\n e.printStackTrace();\n} }");

        assertThat(validator.validate(context(root, enabled()))).hasSize(1);
    }

    @Test
    void commentedCallsAreSkipped() throws Exception {
        write(root, "src/main/java/A.java", "class A {\n  // System.out.println(\"x\");\n  /* System.err.println(1); */\n}");

        assertThat(validator.validate(context(root, enabled()))).isEmpty();
    }

    @Test
    void testSourcesAreSkipped() throws Exception {
        write(root, "src/test/java/ATest.java", "class ATest { void f() { System.out.println(1); } }");

        assertThat(validator.validate(context(root, enabled()))).isEmpty();
    }

    @Test
    void printlnIsReportedOnce() throws Exception {
        write(root, "src/main/java/A.java", "class A {\n  void f() {\n    System.out.println(\"hi\");\n  }\n}");

        assertThat(validator.validate(context(root, enabled()))).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.WARNING);
            assertThat(f.ruleId()).isEqualTo("HM-SRC-002");
            assertThat(f.location()).isEqualTo(FindingLocation.at("src/main/java/A.java", 3));
        });
    }

    @Test
    void methodReferenceAppendAndWriteAreReported() throws Exception {
        write(root, "src/main/java/A.java", String.join("\n",
                "class A { void f(java.util.List<String> names) {",
                "  names.forEach(System.out::println);",
                "  System.out.append(\"done\");",
                "  System.err.write(33);",
                "  System.out.println(\"done\");",
                "} }"));

        assertThat(validator.validate(context(root, enabled()))).hasSize(4)
                .extracting(f -> f.location().startLine()).containsExactly(2, 3, 4, 5);
    }

    @Test
    void namesInsideStringLiteralsAreNotCalls() throws Exception {
        write(root, "src/main/java/A.java",
                "class A {\n  String[] p = {\"System.out.print\", \"System.out::println\","
                        + " \"System.out.append(\", \".printStackTrace(\"};\n}");

        assertThat(validator.validate(context(root, enabled()))).isEmpty();
    }

    @Test
    void messageNamesTheCall() throws Exception {
        write(root, "src/main/java/A.java", "class A { void f() {\n System.err.printf(\"%d\", 1);\n} }");

        assertThat(validator.validate(context(root, enabled()))).singleElement()
                .satisfies(f -> assertThat(f.message()).contains("'System.err.printf('"));
    }

    @Test
    void javadocLinesWithoutStarAreSkipped() throws Exception {
        write(root, "src/main/java/A.java",
                "class A {\n  /**\n   Reads a page.\n   <pre>\n     System.out.println(1);\n   </pre>\n  */\n  void f() {}\n}");

        assertThat(validator.validate(context(root, enabled()))).isEmpty();
    }

    @Test
    void codeAroundCommentsIsStillReported() throws Exception {
        write(root, "src/main/java/A.java", String.join("\n",
                "class A { void f() {",
                "  System.out.println(1); /* note */",
                "  /* note */ System.out.println(2);",
                "  String p = \"src/*\";",
                "  System.out.println(3);",
                "  // /*",
                "  System.out.println(4);",
                "  String t = \"\"\"",
                "    /*",
                "    \"\"\";",
                "  System.out.println(5);",
                "} }"));

        assertThat(validator.validate(context(root, enabled()))).hasSize(5);
    }

    @Test
    void messageUsesPathFromProjectFolder() throws Exception {
        write(root, "src/main/java/A.java", "class A { void f() { System.out.println(1); } }\n");

        assertThat(validator.validate(context(root, enabled())))
                .singleElement()
                .satisfies(f -> assertThat(f.message())
                        .contains("src/main/java/A.java")
                        .doesNotContain(root.toString()));
    }

    @Test
    void ioAndStaticImportsAreReported() throws Exception {
        write(root, "src/main/java/A.java", String.join("\n",
                "import static java.lang.System.out;",
                "import static java.lang.IO.println;",
                "class A { void f(Exception e) {",
                " IO.println(1);", " IO.print(2);", " Runnable r = IO::println;",
                " out.println(3);", " println(4);", " e.printStackTrace(System.err);",
                " System.out", ".println(5);", "} }"));
        assertThat(validator.validate(context(root, enabled()))).hasSize(8);
    }

    @Test
    void ownIoAndBareOutAreNotReported() throws Exception {
        write(root, "src/main/java/A.java", String.join("\n",
                "import com.example.IO;",
                "class A { PrintStream out; void f(Exception e) {",
                " IO.println(1); out.println(2); e.printStackTrace(new PrintWriter(w));",
                "} }"));
        assertThat(validator.validate(context(root, enabled()))).isEmpty();
    }

    @Test
    void ownIoInSamePackageIsNotReported() throws Exception {
        write(root, "src/main/java/app/IO.java", "package app; public class IO { static void println(int i) {} }");
        write(root, "src/main/java/app/A.java", "package app; class A { void f() { IO.println(1); } }");
        assertThat(validator.validate(context(root, enabled()))).isEmpty();
    }

    @Test
    void ownIoDeclaredInSameFileIsNotReported() throws Exception {
        write(root, "src/main/java/app/A.java", String.join("\n",
                "package app;", "class IO { static void println(int i) {} }",
                "class A { void f() { IO.println(1); } }"));
        assertThat(validator.validate(context(root, enabled()))).isEmpty();
    }

    @Test
    void fullyQualifiedOtherIoIsNotReported() throws Exception {
        write(root, "src/main/java/app/A.java",
                "package app; class A { void f() { com.acme.IO.println(1); } }");
        assertThat(validator.validate(context(root, enabled()))).isEmpty();
    }

    @Test
    void fullyQualifiedJavaLangIoIsReported() throws Exception {
        write(root, "src/main/java/app/A.java",
                "package app; class A { void f() { java.lang.IO.println(1); } }");
        assertThat(validator.validate(context(root, enabled()))).hasSize(1);
    }
}
