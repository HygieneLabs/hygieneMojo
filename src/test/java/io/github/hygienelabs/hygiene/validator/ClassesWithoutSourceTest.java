package io.github.hygienelabs.hygiene.validator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static io.github.hygienelabs.hygiene.validator.TestJars.classFile;
import static io.github.hygienelabs.hygiene.validator.TestJars.classes;
import static io.github.hygienelabs.hygiene.validator.TestJars.texts;
import static io.github.hygienelabs.hygiene.validator.TestJars.zip;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClassesWithoutSourceTest {

    private static final String SHOP = """
            package shop;

            import java.util.function.Supplier;

            public class Shop {
                interface Part { enum Size { SMALL { int cm() { return 1; } }, BIG; int cm() { return 9; } } }
                record Price(int cents) { @interface Checked {} }
                static class $Odd$Name {}
                Object anonymous = new Object() { Object inside = new Object() {}; };
                Supplier<String> lambda = () -> "x";

                Object local() {
                    class Local { class Deep {} }
                    return new Local().new Deep();
                }
            }

            class Helper { class Inner {} }
            """;

    @TempDir
    Path root;

    private ClassesWithoutSource read(File jar, File sources) throws IOException {
        return ClassesWithoutSource.read(jar, sources);
    }

    private File jar() {
        return root.resolve("lib.jar").toFile();
    }

    // everything that javac makes, as a jar
    private File compile(Map<String, String> sources, String option) throws IOException {
        Path work = Files.createDirectories(root.resolve("work"));
        List<String> arguments = new ArrayList<>(List.of(option, "-Xpkginfo:always", "-d", work.resolve("classes").toString()));
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = work.resolve("src").resolve(source.getKey());
            Files.createDirectories(file.getParent());
            arguments.add(Files.writeString(file, source.getValue()).toString());
        }
        assertThat(ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments.toArray(String[]::new))).isZero();

        Map<String, byte[]> entries = new LinkedHashMap<>();
        Path classes = work.resolve("classes");
        try (Stream<Path> found = Files.walk(classes)) {
            for (Path file : found.filter(Files::isRegularFile).sorted().toList()) {
                entries.put(classes.relativize(file).toString().replace(File.separatorChar, '/'), Files.readAllBytes(file));
            }
        }
        return zip(jar().toPath(), entries);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-g", "-g:none"})
    void findsTheSourceOfEverythingThatJavaCompiles(String debug) throws IOException {
        Map<String, String> sources = Map.of("shop/Shop.java", SHOP, "shop/package-info.java",
                "@Deprecated package shop;", "module-info.java", "module shop {}");
        File jar = compile(sources, debug);

        ClassesWithoutSource found = read(jar, texts(root.resolve("sources.jar"),
                sources.entrySet().stream().flatMap(source -> Stream.of(source.getKey(), source.getValue())).toArray(String[]::new)));

        assertThat(found.paths()).isEmpty();
        // the module-info has no code
        assertThat(found.classes()).isGreaterThanOrEqualTo(14);
        assertThat(found.isEverything()).isFalse();
    }

    @Test
    void aJarWithoutSourcesHasNone() throws IOException {
        File jar = classes(jar().toPath(), "a/B", "B.java", "a/C", "C.java");

        ClassesWithoutSource found = read(jar, null);
        assertThat(found.paths()).containsExactly("a/B.class", "a/C.class");
        assertThat(found.isEverything()).isTrue();

        // such as the starters of spring boot
        assertThat(read(texts(root.resolve("starter.jar"), "META-INF/LICENSE", "text"), null).isEverything()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({
            "a/Hidden, Hidden.java",
            // says another file, which is there
            "a/Hidden, Texts.java",
            "a/Texts$Hidden, Texts.java",
            "a/Texts$Part$Hidden, Texts.java",
            "a/Texts$1Hidden, Texts.java",
            // the file is there in another package only
            "b/Texts, Texts.java",
            "a/Hidden,",
            "a/Texts$Hidden,",
            "a/Hidden, Words.kt",
            "a/HiddenKt, Words.kt",
            "a/Hidden__WordsKt$a, Other.kt",
            "a/Hidden, ../Texts.java",
            "a/Hidden, noending",
            "a/Hidden, ''"
    })
    void findsAClassWithoutSource(String name, String source) throws IOException {
        File jar = classes(jar().toPath(), "a/Texts", "Texts.java", "a/Texts$Part", "Texts.java", name, source);
        File sources = texts(root.resolve("sources.jar"),
                "a/Texts.java", "package a; class Texts { class Part {} /* import of nothing */ }",
                "a/Words.kt", "package a\nclass Words { }\nfun hidden() = 1");

        assertThat(read(jar, sources).paths()).containsExactly(name + ".class");
    }

    @Test
    void findsAClassInAnUnexpectedPlace() throws IOException {
        byte[] known = classFile("a/Texts", "Texts.java");
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("a/Texts.class", known);
        entries.put("META-INF/versions/11/a/Texts.class", known);
        entries.put("a/logo.dat", known);
        entries.put("xa/Texts.class", known);
        entries.put("other/Texts.class", known);
        entries.put("a/cut.class", Arrays.copyOf(known, 40));
        // programs for macOS, and something short
        entries.put("native/lib.jnilib", new byte[]{(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0, 0, 2, 1});
        entries.put("a/short.class", new byte[]{(byte) 0xCA, (byte) 0xFE});
        entries.put("empty/", new byte[0]);
        byte[] unknownConstant = known.clone();
        unknownConstant[10] = 99;
        entries.put("a/strange.class", unknownConstant);

        ClassesWithoutSource found = read(zip(jar().toPath(), entries), texts(root.resolve("sources.jar"),
                "a/Texts.java", "package a; class Texts {}"));

        assertThat(found.paths()).containsExactly(
                "a/cut.class", "a/logo.dat", "a/strange.class", "other/Texts.class", "xa/Texts.class");
        assertThat(found.classes()).isEqualTo(7);
    }

    @Test
    void theSourcesOfAnotherJavaVersionCanBeInAFolder() throws IOException {
        File jar = zip(jar().toPath(), Map.of(
                "META-INF/versions/21/a/New.class", classFile("a/New", "New.java"),
                "META-INF/versions/21/a/Hidden.class", classFile("a/Hidden", "Hidden.java")));

        assertThat(read(jar, texts(root.resolve("sources.jar"), "java21/a/New.java", "package a; class New {}")).paths())
                .containsExactly("META-INF/versions/21/a/Hidden.class");
    }

    @Test
    void knowsTheClassesOfLombok() throws IOException {
        File jar = classes(jar().toPath(), "a/User", "User.java", "a/User$UserBuilder", "User.java",
                "a/User$UserBuilderImpl", "User.java", "a/User$Fields", "User.java", "a/User$Hidden", "User.java",
                "a/Role$RoleBuilder", "Role.java", "a/Plain$PlainBuilder", "Plain.java");
        File sources = texts(root.resolve("sources.jar"),
                "a/User.java", "package a;\nimport lombok.Builder;\n@Builder class User {}",
                "a/Role.java", "package a; @lombok.Builder class Role {}",
                "a/Plain.java", "package a; class Plain { String text = \"lombok\"; }");

        assertThat(read(jar, sources).paths()).containsExactly("a/Plain$PlainBuilder.class", "a/User$Hidden.class");
    }

    @Test
    void knowsTheClassesOfKotlin() throws IOException {
        File jar = classes(jar().toPath(),
                "okio/Buffer", "Buffer.kt", "okio/Buffer$Companion", "Buffer.kt",
                "okio/WordsKt", "Words.kt", "okio/_Tiny_wordsKt$run$1", "-tiny.words.kt",
                "okio/-Base64", "Base64.kt", "okio/-Old", "Base64.kt",
                // several files in one class, which doesn't say any of them
                "okio/AllKt", null, "okio/AllKt__WordsKt", "Words.kt",
                // the copy of an inline function from another library, and one that says nothing
                "okio/Buffer$sort$$inlined$sortedBy$1", "Comparisons.kt", "okio/Buffer$map$$inlined$map$1", null,
                "okio/Buffer$Hidden", "Comparisons.kt", "okio/EvilKt", null);
        File sources = texts(root.resolve("sources.jar"),
                "commonMain/Buffer.kt", "package okio\nclass Buffer", "jvmMain/Words.kt", "fun words() = 1",
                "jvmMain/-tiny.words.kt", "fun tiny() = 1",
                "commonMain/Base64.kt", "@file:JvmName(\"-Base64\")\nobject `-Old`");

        assertThat(read(jar, sources).paths()).containsExactly("okio/Buffer$Hidden.class", "okio/EvilKt.class");
    }

    @Test
    void knowsTheClassesOfScalaAndGroovy() throws IOException {
        File jar = classes(jar().toPath(), "a/Cart$", "Cart.scala", "a/Cart$$anon$1", "Cart.scala",
                "a/Hidden$", "Cart.scala", "a/Run", "Run.groovy", "a/package-info", "package-info.groovy");
        File sources = texts(root.resolve("sources.jar"), "a/Cart.scala", "object Cart", "a/Run.groovy", "println 1",
                "a/package-info.groovy", "package a");

        assertThat(read(jar, sources).paths()).containsExactly("a/Hidden$.class");
    }

    @Test
    void aFileThatIsNoJarIsAnError() throws IOException {
        File broken = Files.writeString(root.resolve("broken.jar"), "<html>Sign in</html>").toFile();
        File jar = classes(jar().toPath(), "a/B", "B.java");

        assertThatThrownBy(() -> read(broken, null)).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> read(jar, broken)).isInstanceOf(IOException.class);
    }
}
