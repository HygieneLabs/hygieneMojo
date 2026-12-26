package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.validator.NewHelpers.Helper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LibraryHelpersTest {

    @TempDir
    Path root;

    private LibraryHelpers library;

    // compiles the sources, a map of file names and contents, into a jar
    static void library(Path jar, Map<String, String> sources) throws IOException {
        Path work = Files.createTempDirectory(Files.createDirectories(jar.getParent()), "library");
        List<String> arguments = new ArrayList<>(List.of("-nowarn", "-proc:none", "-d", work.resolve("classes").toString()));
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = work.resolve("src").resolve(source.getKey());
            Files.createDirectories(file.getParent());
            arguments.add(Files.writeString(file, source.getValue()).toString());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler.run(null, OutputStream.nullOutputStream(), OutputStream.nullOutputStream(), arguments.toArray(String[]::new))).isZero();

        Path classes = work.resolve("classes");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar)); Stream<Path> files = Files.walk(classes)) {
            for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                zip.putNextEntry(new ZipEntry(classes.relativize(file).toString().replace(File.separatorChar, '/')));
                Files.copy(file, zip);
            }
        }
    }

    @BeforeEach
    void compile() throws Exception {
        Path jar = root.resolve("texts.jar");
        library(jar, Map.of(
                "lib/Texts.java", """
                        package lib;
                        import java.io.*;
                        import java.util.*;
                        public class Texts {
                            static { if (true) throw new IllegalStateException("code of the library ran"); }
                            public static boolean isBlank(CharSequence s) { return true; }
                            public static boolean isBlank(Object any) { return true; }
                            public static String cut(String s) { return s; }
                            public static boolean check(String s) { return true; }
                            public static File remove(File f) { return f; }
                            public static long copy(InputStream in, OutputStream out) { return 0; }
                            public static ArrayList<String> lines(Reader in) { return null; }
                            @Deprecated public static boolean isOld(String s) { return true; }
                            static boolean isHidden(String s) { return true; }
                            public boolean isBig(String s) { return true; }
                            public static class Nested { public static boolean isNested(String s) { return true; } }
                        }
                        class Private { public static boolean isPrivate(String s) { return true; } }
                        """,
                "lib/Words.java", "package lib; public class Words { public static boolean isBlank(String s) { return true; } }",
                "lib/Old.java", "package lib; @Deprecated public class Old { public static boolean isOld(String s) { return true; } }",
                "lib/internal/Own.java", "package lib.internal; public class Own { public static boolean isOwn(String s) { return true; } }"));
        library = LibraryHelpers.read(jar.toFile(), Set.of("isBlank", "cut", "check", "remove", "copy", "lines",
                "isOld", "isHidden", "isBig", "isNested", "isPrivate", "isOwn"));
    }

    private List<String> matching(Class<?> returnType, String name, Class<?>... parameters) {
        return library.matching(new Helper(name, List.of(parameters), returnType, 1, 1)).stream()
                .map(method -> method.getDeclaringClass().getSimpleName() + "."
                        + NewHelpers.signature(method.getName(), List.of(method.getParameterTypes()))).toList();
    }

    @Test
    void theClosestMethodComesFirst() {
        assertThat(matching(boolean.class, "isBlank", String.class)).containsExactly("Words.isBlank(String)", "Texts.isBlank(CharSequence)");
        assertThat(matching(boolean.class, "isBlank", StringBuilder.class)).containsExactly("Texts.isBlank(CharSequence)");
        assertThat(matching(boolean.class, "isBlank", Object.class)).containsExactly("Texts.isBlank(Object)");
    }

    @Test
    void otherTypesDoNotMatch() {
        assertThat(matching(boolean.class, "isBlank", int.class)).isEmpty();
        assertThat(matching(boolean.class, "isBlank", String.class, String.class)).isEmpty();
        assertThat(matching(String.class, "isBlank", String.class)).isEmpty();
        assertThat(matching(Object.class, "cut", String.class)).isEmpty();
        assertThat(matching(Collection.class, "lines", Reader.class)).containsExactly("Texts.lines(Reader)");
    }

    @Test
    void aVoidMethodMatchesWhenNothingImportantIsLost() {
        assertThat(matching(void.class, "remove", File.class)).containsExactly("Texts.remove(File)");
        assertThat(matching(void.class, "copy", InputStream.class, OutputStream.class)).containsExactly("Texts.copy(InputStream, OutputStream)");
        assertThat(matching(void.class, "cut", String.class)).isEmpty();
        assertThat(matching(void.class, "check", String.class)).isEmpty();
    }

    @Test
    void whatUsersShouldNotCallIsLeftOut() {
        for (String name : List.of("isOld", "isHidden", "isBig", "isNested", "isPrivate", "isOwn")) {
            assertThat(matching(boolean.class, name, String.class)).as(name).isEmpty();
        }
    }

    @Test
    void aClassThatNeedsAMissingLibraryIsSkipped() throws Exception {
        Path jar = root.resolve("optional.jar");
        library(jar, Map.of(
                "lib/A.java", "package lib; public class A { public static boolean isA(String s) { return true; } public static other.B b() { return null; } }",
                "lib/C.java", "package lib; public class C { public static boolean isA(String s) { return true; } }",
                "other/B.java", "package other; public class B {}"));
        try (FileSystem zip = FileSystems.newFileSystem(jar)) {
            Files.delete(zip.getPath("other/B.class"));
        }
        library = LibraryHelpers.read(jar.toFile(), Set.of("isA"));

        assertThat(matching(boolean.class, "isA", String.class)).containsExactly("C.isA(String)");
    }

    @Test
    void aFileThatIsNoJarIsAnError() throws Exception {
        File file = Files.writeString(root.resolve("no.jar"), "not a jar").toFile();

        assertThatThrownBy(() -> LibraryHelpers.read(file, Set.of("isBlank"))).isInstanceOf(IOException.class);
    }
}
