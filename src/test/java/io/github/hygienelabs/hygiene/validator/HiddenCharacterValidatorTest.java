package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

// the characters are written as escapes, so that this file does not contain them
class HiddenCharacterValidatorTest {

    private static final String OVERRIDE = "\u202E";
    private static final String TAG_A = new String(Character.toChars(0xE0041));
    private static final String SELECTOR = new String(Character.toChars(0xE0110));

    @TempDir
    Path root;

    private List<Finding> run() {
        return new HiddenCharacterValidator().validate(context(root));
    }

    @Test
    void directionOverrideInCodeIsError() throws Exception {
        write(root, "src/main/java/A.java", "class A {\n  // " + OVERRIDE + " } \u2066if (admin)\n}\n");

        assertThat(run()).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.ERROR);
            assertThat(f.ruleId()).isEqualTo("HM-SRC-004");
            assertThat(f.message()).contains("U+202E RIGHT-TO-LEFT OVERRIDE", "U+2066 LEFT-TO-RIGHT ISOLATE")
                    .doesNotContain(OVERRIDE);
            assertThat(f.location()).isEqualTo(FindingLocation.at("src/main/java/A.java", 2));
        });
    }

    @ParameterizedTest
    @CsvSource({"messages_ar.properties, WARNING", "README.md, WARNING", "AGENTS.md, ERROR", "pom.xml, ERROR",
            ".cursor/rules/java.mdc, ERROR", ".github/copilot-instructions.md, ERROR", ".mcp.json, ERROR",
            ".github/workflows/ci.yml, ERROR", "Dockerfile, ERROR", "Jenkinsfile, ERROR", "Makefile, ERROR",
            "src/App.vue, ERROR", "src/style.css, ERROR", ".env, ERROR", ".env.dev, ERROR", "mvnw, ERROR", "gradlew, ERROR",
            ".husky/pre-commit, ERROR", ".githooks/pre-push, ERROR", "Containerfile, ERROR", "Containerfile.dev, ERROR",
            "CODEOWNERS, ERROR", "src/app.rb, ERROR",
            "src/app.php, ERROR", "src/app.rs, ERROR", "src/app.c, ERROR", "src/App.cs, ERROR", "src/app.mjs, ERROR",
            "src/app.proto, ERROR"})
    void directionOverrideCanBelongToTextButNotToInstructions(String file, Severity expected) throws Exception {
        write(root, file, "text " + OVERRIDE + "\n");

        assertThat(run()).extracting(Finding::severity).containsExactly(expected);
    }

    @Test
    void hiddenCharacterInAFileNameIsShownAsItsCode() throws Exception {
        write(root, "src/main/java/Payment.java", "class Payment {}\n");
        try {
            write(root, "src/main/java/Pay\u200Bment.java", "class Payment2 {}\n");
        } catch (InvalidPathException e) {
            assumeTrue(false, "the file system of this machine can't store the name");
        }

        assertThat(run()).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.WARNING);
            assertThat(f.message()).contains("src/main/java/Pay<U+200B>ment.java", "U+200B ZERO WIDTH SPACE")
                    .doesNotContain("\u200B");
            assertThat(f.location()).isEqualTo(FindingLocation.file("src/main/java/Pay\u200Bment.java"));
        });
    }

    @Test
    void folderWithAHiddenCharacterIsReportedOnce() throws Exception {
        try {
            write(root, "do\u200Bcs/a.png", "x");
            write(root, "do\u200Bcs/b.png", "x");
            write(root, "do\u200Bcs/more/c\u200B.png", "x");
        } catch (InvalidPathException e) {
            assumeTrue(false, "the file system of this machine can't store the name");
        }

        assertThat(run()).hasSize(2).noneSatisfy(f -> assertThat(f.message()).contains("\u200B"))
                .satisfiesExactly(folder -> {
                    assertThat(folder.message()).contains("in the name of do<U+200B>cs — U+200B");
                    assertThat(folder.location()).isEqualTo(FindingLocation.file("do\u200Bcs/a.png"));
                }, file -> {
                    assertThat(file.message()).contains("in the name of do<U+200B>cs/more/c<U+200B>.png — U+200B");
                    assertThat(file.location()).isEqualTo(FindingLocation.file("do\u200Bcs/more/c\u200B.png"));
                });
    }

    @Test
    void disguisedTextIsErrorEverywhere() throws Exception {
        write(root, "a.md", "hello" + TAG_A + TAG_A + "\n");
        write(root, "b.txt", "hello" + SELECTOR + SELECTOR + "\n");

        assertThat(run()).hasSize(2).allSatisfy(f -> assertThat(f.severity()).isEqualTo(Severity.ERROR));
    }

    @Test
    void sameSelectorRepeatedIsOnlyAWarning() throws Exception {
        write(root, "README.md", "I \u2764\uFE0F\uFE0F\uFE0F Java\n");
        write(root, "A.java", "// \u2764\uFE0F\uFE0F\uFE0F\n");
        write(root, "bundle.js", "f();".repeat(200) + "\u2764\uFE0F\uFE0F\uFE0F\n");

        assertThat(run()).hasSize(2).allSatisfy(f -> assertThat(f.severity()).isEqualTo(Severity.WARNING));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\uFE0F\uFE0F\uFE00", "\uFE00\uFE0F\uFE0F", "\uFE0F\uFE0F\uFE0F\uFE00"})
    void differentSelectorsInARowAreError(String selectors) throws Exception {
        write(root, "README.md", "hello" + selectors + "\n");
        write(root, "bundle.js", "f();".repeat(200) + selectors + "\n");

        assertThat(run()).hasSize(2).allSatisfy(f -> assertThat(f.severity()).isEqualTo(Severity.ERROR));
    }

    @Test
    void bundledScriptsAreSearchedForDisguisedTextOnly() throws Exception {
        String padding = "f();".repeat(200);
        write(root, "bundle.js", padding + "/[" + OVERRIDE + "\u200B]/\n");
        assertThat(run()).isEmpty();

        write(root, "bundle.js", padding + SELECTOR + SELECTOR + "\n");
        assertThat(run()).hasSize(1);
    }

    @Test
    void blanksAreWarnings() throws Exception {
        write(root, "A.java", "class A { int a\u200B = 1; }\nclass \u3164 {}\n x\uFEFF\n");

        assertThat(run()).hasSize(3).allSatisfy(f -> assertThat(f.severity()).isEqualTo(Severity.WARNING));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\uFEFFclass A {}",
            "family \uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67 and heart \u2764\uFE0F",
            "warning \u26A0\uFE0F\uFE0F with the selector twice",
            "\u0645\u06CC\u200C\u062E\u0648\u0627\u0647\u0645",
            "String s = \"\\u202E\";"
    })
    void ordinaryTextPasses(String line) throws Exception {
        write(root, "A.java", line + "\n");

        assertThat(run()).isEmpty();
    }

    @Test
    void flagOfScotlandPasses() throws Exception {
        StringBuilder flag = new StringBuilder().appendCodePoint(0x1F3F4);
        for (char c : "gbsct".toCharArray()) flag.appendCodePoint(0xE0000 + c);
        write(root, "README.md", flag.appendCodePoint(0xE007F) + " made in Scotland\n");

        assertThat(run()).isEmpty();
    }

    @Test
    void binaryAndUnknownFilesAreSkipped() throws Exception {
        write(root, "data.bin", OVERRIDE);
        write(root, "target/A.java", OVERRIDE);

        assertThat(run()).isEmpty();
    }

    @Test
    void hiddenTextIsFoundEvenWithABrokenByteInTheFile() throws Exception {
        // the second line has a latin-1 ü, which is not valid utf-8 on its own
        byte[] first = ("Run the tests." + TAG_A + "\n").getBytes(StandardCharsets.UTF_8);
        byte[] second = "M\u00fcnchen\n".getBytes(StandardCharsets.ISO_8859_1);
        byte[] all = new byte[first.length + second.length];
        System.arraycopy(first, 0, all, 0, first.length);
        System.arraycopy(second, 0, all, first.length, second.length);
        Files.write(root.resolve("AGENTS.md"), all);

        assertThat(run()).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.ERROR);
            assertThat(f.location()).isEqualTo(FindingLocation.at("AGENTS.md", 1));
        });
    }
}
