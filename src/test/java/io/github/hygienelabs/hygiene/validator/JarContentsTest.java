package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.validator.JarContents.Library;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JarContentsTest {

    @TempDir
    Path root;

    // a jar from pairs of a name and a content, which is text or another jar
    static byte[] jar(Object... namesAndContents) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (int i = 0; i < namesAndContents.length; i += 2) {
                zip.putNextEntry(new ZipEntry((String) namesAndContents[i]));
                zip.write(namesAndContents[i + 1] instanceof byte[] content ? content
                        : ((String) namesAndContents[i + 1]).getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    // what maven writes into the jar of a library
    static byte[] library(String group, String artifact, String version) throws IOException {
        return jar(properties(group, artifact), "groupId=" + group + "\nartifactId=" + artifact + "\nversion=" + version);
    }

    static String properties(String group, String artifact) {
        return "META-INF/maven/" + group + "/" + artifact + "/pom.properties";
    }

    private List<Library> libraries(byte[] jar) throws IOException {
        return JarContents.libraries(Files.write(root.resolve("app.jar"), jar).toFile());
    }

    @Test
    void findsLibrariesThatWereUnpackedIntoTheJar() throws Exception {
        assertThat(libraries(jar(
                "com/example/App.class", "",
                properties("com.example", "parser"), "version=1.4.0",
                "META-INF/maven/com.example/parser/pom.xml", "<project/>",
                "META-INF/maven/plugin.xml", "<plugin/>",
                properties("com.example", "cache"), "version = 2.1.0\r\n")))
                .containsExactly(
                        new Library("com.example:parser", "1.4.0", null),
                        new Library("com.example:cache", "2.1.0", null));
    }

    @Test
    void findsLibrariesInJarsInsideTheJar() throws Exception {
        byte[] hidden = jar(
                properties("com.example", "client"), "version=3.0.0",
                properties("com.example", "queue"), "version=4.0.5");

        assertThat(libraries(jar(
                "BOOT-INF/lib/client-3.0.0.jar", hidden,
                "WEB-INF/lib/cache-2.1.0.JAR", library("com.example", "cache", "2.1.0"),
                "app.war", jar("WEB-INF/lib/parser.jar", library("com.example", "parser", "1.4.0")))))
                .containsExactly(
                        new Library("com.example:client", "3.0.0", "BOOT-INF/lib/client-3.0.0.jar"),
                        new Library("com.example:queue", "4.0.5", "BOOT-INF/lib/client-3.0.0.jar"),
                        new Library("com.example:cache", "2.1.0", "WEB-INF/lib/cache-2.1.0.JAR"),
                        new Library("com.example:parser", "1.4.0", "WEB-INF/lib/parser.jar"));
    }

    @Test
    void theClassesOfAWarOrABootJarCountToo() throws Exception {
        assertThat(libraries(jar("WEB-INF/classes/" + properties("com.example", "parser"), "version=1.4.0")))
                .containsExactly(new Library("com.example:parser", "1.4.0", null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "version=", "version=${revision}", "groupId=com.example", "version=\\u00zz"})
    void aLibraryWithoutAUsableVersionStillCounts(String content) throws Exception {
        assertThat(libraries(jar(properties("com.example", "parser"), content)))
                .containsExactly(new Library("com.example:parser", null, null));
    }

    @Test
    void aJarInsideThatCannotBeReadDoesNotHideTheOthers() throws Exception {
        byte[] library = library("com.example", "parser", "1.4.0");
        byte[] notUtf8 = library("com.example", "xx", "1.4.0");
        for (int i = 0; i < notUtf8.length - 1; i++) {
            if (notUtf8[i] == 'x' && notUtf8[i + 1] == 'x') notUtf8[i] = (byte) 0xFF;
        }

        assertThat(libraries(jar(
                "lib/no.jar", "not a jar",
                "lib/cut-off.jar", Arrays.copyOf(library, 100),
                "lib/names.jar", notUtf8,
                "lib/parser.jar", library)))
                .containsExactly(new Library("com.example:parser", "1.4.0", "lib/parser.jar"));
    }

    @Test
    void anyDamagedByteInAJarInsideDoesNotHideTheOthers() throws Exception {
        byte[] good = jar(
                "lib/parser.jar", library("com.example", "parser", "1.4.0"),
                properties("com.example", "client"), "version=3.0.0");
        for (int i = 0; i < good.length; i++) {
            for (int bit = 0; bit < 8; bit++) {
                byte[] damaged = good.clone();
                damaged[i] ^= (byte) (1 << bit);

                assertThat(libraries(jar("lib/damaged.jar", damaged, "lib/cache.jar", library("com.example", "cache", "2.1.0"))))
                        .as("bit %d of byte %d", bit, i)
                        .contains(new Library("com.example:cache", "2.1.0", "lib/cache.jar"));
            }
        }
    }

    @Test
    void readsAnExecutableJarThatStartsWithAScript() throws Exception {
        ByteArrayOutputStream executable = new ByteArrayOutputStream();
        executable.writeBytes("#!/bin/bash\nexit 0\n".getBytes(StandardCharsets.UTF_8));
        executable.writeBytes(library("com.example", "parser", "1.4.0"));

        assertThat(libraries(executable.toByteArray())).containsExactly(new Library("com.example:parser", "1.4.0", null));
    }

    @Test
    void stopsAtAnUnusualDepth() throws Exception {
        byte[] nested = library("com.example", "parser", "1.4.0");
        for (int i = 0; i < 20; i++) nested = jar("lib/inner.jar", nested);

        assertThat(libraries(nested)).isEmpty();
    }

    @Test
    void aFileThatIsNoJarIsAnError() {
        assertThatThrownBy(() -> libraries("not a jar".getBytes(StandardCharsets.UTF_8))).isInstanceOf(IOException.class);
    }
}
