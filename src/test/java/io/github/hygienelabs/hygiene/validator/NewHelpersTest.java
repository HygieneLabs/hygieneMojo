package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.validator.NewHelpers.Helper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;

class NewHelpersTest {

    private static final String IMPORTS = "import java.util.List;\nimport java.io.*;\nimport com.example.Order;\n";

    private static List<String> signatures(String code) {
        return new NewHelpers(IMPORTS + "class Texts {\n" + code + "\n}").helpers().stream()
                .map(helper -> helper.returnType().getSimpleName() + " " + helper.signature()).toList();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "static boolean isBlank(String s) {} | boolean isBlank(String)",
            "private static final boolean isBlank(final String s) throws IOException {} | boolean isBlank(String)",
            "static public String[] split(String s, char... by) {} | String[] split(String, char[])",
            "static int[][] turn(int[][] m, int by[]) {} | int[][] turn(int[][], int[])",
            "static @Nullable String cut(@NotNull(\"s\") String s, @Min(1) int max) {} | String cut(String, int)",
            "static java.util.List<String> lines(java.io.File f) {} | List lines(File)",
            "static List<List<String>> chunks(List<? extends CharSequence> all, int size) {} | List chunks(List, int)",
            "static <T> T first(List<T> all) {} | Object first(List)",
            "static <K, T extends Comparable<? super T>> T max(T a, T b) {} | Comparable max(Comparable, Comparable)",
            "static <E extends Exception & Closeable> void close(E e) {} | void close(Exception)",
            "static void copy(Reader in, Writer out) {} | void copy(Reader, Writer)"
    })
    void readsTheTypes(String code, String signature) {
        assertThat(signatures(code)).containsExactly(signature);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "boolean isBlank(String s) {}",
            "static boolean isBlank() {}",
            "static void main(String[] args) {}",
            "static String normalize(String version) {}",
            "static int count(Order order) {}",
            "static Order first(List<Order> all) {}",
            "static <T extends Order> int count(T order) {}",
            "static int count(Unknown x) {}",
            "static int count(com.example.Item x) {}",
            "static final int MAX = max(1, 2);",
            "static record Point(int x) {}",
            "static { load(1); }",
            "// static boolean isBlank(String s) {}",
            "/* static boolean isBlank(String s) {} */",
            "String code = \"static boolean isBlank(String s) {}\";",
            "String code = \"\"\"\n static boolean isBlank(String s) {}\n \"\"\";",
            "static void broken(int[][][][] deep) {}",
            "static void[] broken(int a) {}",
            "static int broken(void a) {}"
    })
    void ignoresEverythingElse(String code) {
        assertThat(signatures(code)).isEmpty();
    }

    @Test
    void knowsTheLines() {
        NewHelpers file = new NewHelpers("""
                class Texts {
                    /* a comment
                       with two lines */
                    static boolean
                        isBlank(String text,
                                int from) {
                    }
                }""");

        assertThat(file.helpers()).singleElement().satisfies(helper -> {
            assertThat(helper.line()).isEqualTo(5);
            assertThat(helper.lastLine()).isEqualTo(6);
        });
    }

    @Test
    void aBraceInATextDoesNotHideTheNextMethod() {
        assertThat(signatures("""
                static String open(String s) { return '"' + "{\\"" + s; } // it's {
                static String close(String s) { return s; }"""))
                .containsExactly("String open(String)", "String close(String)");
    }

    @Test
    void findsCallsOfALibrary() {
        String type = "org.apache.commons.lang3.StringUtils";

        assertThat(new NewHelpers("import " + type + ";\nclass A { boolean b = StringUtils . isBlank(\"\"); }").calls(type, "isBlank")).isTrue();
        assertThat(new NewHelpers("class A { boolean b = " + type + ".isBlank(\"\"); }").calls(type, "isBlank")).isTrue();
        assertThat(new NewHelpers("import " + type + ";\nclass A { boolean b = StringUtils.isEmpty(\"\"); }").calls(type, "isBlank")).isFalse();
        assertThat(new NewHelpers("class A { boolean b = StringUtils.isBlank(\"\"); }").calls(type, "isBlank")).isFalse();
    }

    @Test
    void longAndUnfinishedCodeTakesNoTime() {
        String code = "static <".repeat(20_000) + "static a b(" + "a<".repeat(20_000) + "/*" + "\"".repeat(20_001);

        assertTimeout(Duration.ofSeconds(5), () -> assertThat(new NewHelpers(code).helpers()).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"\"\"\nab \"\" \\\"\"\"%s\"\"\"", "\"%s\"", "/*%s*/", "'%s'", "@Name(%s)"})
    void longTextsAreSkipped(String text) {
        String code = "Object o = " + text.formatted("x\\n".repeat(50_000)) + ";\nstatic boolean isBlank(String s) {}";

        assertThat(signatures(code)).containsExactly("boolean isBlank(String)");
    }

    @Test
    void theSignatureIsShort() {
        assertThat(new Helper("join", List.of(String[].class, char.class), String.class, 1, 1).signature()).isEqualTo("join(String[], char)");
    }
}
