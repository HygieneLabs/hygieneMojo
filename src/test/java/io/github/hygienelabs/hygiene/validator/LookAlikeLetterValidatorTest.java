package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

// the letters are written as escapes, so that a reader can see them. the java compiler turns
// them into the letters, and that is what ends up in the files
class LookAlikeLetterValidatorTest {

    @TempDir
    Path root;

    private List<Finding> run() {
        return new LookAlikeLetterValidator().validate(context(root));
    }

    private List<Finding> runOn(String code) throws Exception {
        write(root, "src/main/java/Login.java", code);
        return run();
    }

    @Test
    void cyrillicLetterInALatinNameIsReported() throws Exception {
        assertThat(runOn("class Login {\n    boolean isAdmin;\n    boolean is\u0410dmin;\n}\n"))
                .singleElement().satisfies(f -> {
                    assertThat(f.severity()).isEqualTo(Severity.WARNING);
                    assertThat(f.ruleId()).isEqualTo("HM-SRC-007");
                    assertThat(f.message())
                            .contains("is<U+0410>dmin", "U+0410 CYRILLIC CAPITAL LETTER A, which looks like A")
                            .doesNotContain("\u0410");
                    assertThat(f.location()).isEqualTo(FindingLocation.at("src/main/java/Login.java", 3));
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "int \u0440rice;",                  // cyrillic er at the start
            "int pric\u0435;",                  // cyrillic ie at the end
            "int MAX_\u0421OUNT;",              // after an underscore
            "int \u039Fffset;",                 // greek omicron
            "void l\u043Egin() {}",             // a method
            "@Dep\u0433ecated2\u0430 int x;",   // the last letter, the other one can be seen
            "int a = b + us\u0435r.id;",        // where it is used
            "int x; /* \u0416 */ int us\u0435r;",
            "char c = '\"'; int us\u0435r;",
            "String s = \"\\\"\"; int us\u0435r;"})
    void eachPlaceInTheCodeCounts(String line) throws Exception {
        assertThat(runOn("class A {\n" + line + "\n}\n")).singleElement()
                .satisfies(f -> assertThat(f.location().startLine()).isEqualTo(2));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "// is\u0410dmin",
            "int x; // is\u0410dmin",
            "/* is\u0410dmin */",
            "/*\n * is\u0410dmin\n */",
            "String s = \"is\u0410dmin\";",
            "String s = \"\\\"is\u0410dmin\";",
            "String s = \"\"\"\n  is\u0410dmin \\\"\"\" is\u0410dmin\n  \"\"\";",
            "char c = '\u0410';"})
    void commentsAndTextsCanBeInAnyLanguage(String line) throws Exception {
        assertThat(runOn("class A {\n" + line + "\n}\n")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "int \u0430\u0440\u0435;",                 // only cyrillic
            "int \u0394x;",                            // a greek delta doesn't look like a latin letter
            "int \u00B5s;",                            // the micro sign
            "int \u03BCs;",                            // the greek mu
            "int \u03B1Max;",                          // alpha, in a formula
            "String get\u0418\u043C\u044F() {}",       // get and a russian word
            "int \u00FCber;",                          // latin with an umlaut
            "int us\\u0435r;"})                        // an escape in the code, a reviewer sees it
    void namesThatNobodyMixesUpAreFine(String line) throws Exception {
        assertThat(runOn("class A {\n" + line + "\n}\n")).isEmpty();
    }

    @Test
    void codeAfterACommentOrATextBlockCounts() throws Exception {
        assertThat(runOn("class A {\n/* text\n*/ int us\u0435r;\nString s = \"\"\"\n  text\n  \"\"\" + us\u0435r;\n}\n"))
                .extracting(f -> f.location().startLine()).containsExactly(3, 6);
    }

    @Test
    void twoNamesInALineAreTwoFindingsAndTheSameNameTwiceIsOne() throws Exception {
        assertThat(runOn("class A {\n  void set(int us\u0435r) { this.us\u0435r = us\u0435r + \u0440rice; }\n}\n"))
                .extracting(Finding::message).satisfiesExactly(
                        first -> assertThat(first).contains("us<U+0435>r"),
                        second -> assertThat(second).contains("<U+0440>rice"));
    }

    @Test
    void eachDisguisedLetterIsNamed() throws Exception {
        assertThat(runOn("class A { int \u0440ric\u0435; }\n")).singleElement()
                .satisfies(f -> assertThat(f.message()).contains("<U+0440>ric<U+0435>",
                        "CYRILLIC SMALL LETTER ER, which looks like p", "CYRILLIC SMALL LETTER IE, which looks like e"));
    }

    @Test
    void testsAreCheckedAndOtherFilesAreNot() throws Exception {
        write(root, "src/test/java/LoginTest.java", "class LoginTest { int us\u0435r; }\n");
        write(root, "README.md", "us\u0435r\n");
        write(root, "target/generated-sources/B.java", "class B { int us\u0435r; }\n");

        assertThat(run()).extracting(f -> f.location().filePath()).containsExactly("src/test/java/LoginTest.java");
    }

    @Test
    void lookAlikeIsFoundEvenWithABrokenByteInTheFile() throws Exception {
        byte[] code = "class A { int us\u0435r; }\n".getBytes(StandardCharsets.UTF_8);
        byte[] broken = "// M\u00fcnchen\n".getBytes(StandardCharsets.ISO_8859_1);
        byte[] all = new byte[code.length + broken.length];
        System.arraycopy(code, 0, all, 0, code.length);
        System.arraycopy(broken, 0, all, code.length, broken.length);
        Files.createDirectories(root.resolve("src/main/java"));
        Files.write(root.resolve("src/main/java/Login.java"), all);

        assertThat(run()).singleElement()
                .satisfies(f -> assertThat(f.location().startLine()).isEqualTo(1));
    }
}
