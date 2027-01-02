package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.link;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

class ValidatorFileUtilsTest {

    @TempDir
    Path root;

    @Test
    void defaultSkipDirectories() {
        for (String dir : List.of("target", ".git", ".idea", ".mvn", "node_modules")) {
            assertThat(ValidatorFileUtils.shouldSkipDirectory(root.resolve(dir).toFile(), context(root))).isTrue();
        }
        assertThat(ValidatorFileUtils.shouldSkipDirectory(root.resolve("src").toFile(), context(root))).isFalse();
    }

    @Test
    void packageNamedTargetIsNotSkipped() throws Exception {
        write(root, "module/pom.xml", "<project/>\n");
        write(root, "src/it/sample/pom.xml", "<project/>\n");

        for (String dir : List.of("src/main/java/com/acme/target", "src/main/java/target", "src/test/kotlin/com/acme/target",
                "module/src/main/groovy/com/acme/target", "src/main/scala/com/acme/target")) {
            assertThat(ValidatorFileUtils.shouldSkipDirectory(root.resolve(dir).toFile(), context(root))).as(dir).isFalse();
        }
        assertThat(ValidatorFileUtils.shouldSkipDirectory(root.resolve("module/target").toFile(), context(root))).isTrue();
        assertThat(ValidatorFileUtils.shouldSkipDirectory(root.resolve("src/it/sample/target").toFile(), context(root))).isTrue();
        assertThat(ValidatorFileUtils.shouldSkipDirectory(root.resolve("tools/target").toFile(), context(root))).isTrue();
    }

    @Test
    void buildFolderInsideSrcIsSkipped() throws Exception {
        write(root, "src/main/rust/native/Cargo.toml", "[package]\n");
        write(root, "src/main/java/sample/pom.xml", "<project/>\n");

        for (String dir : List.of("src/main/rust/native/target", "src/main/java/sample/target", "src/target", "src/java/target")) {
            assertThat(ValidatorFileUtils.shouldSkipDirectory(root.resolve(dir).toFile(), context(root))).as(dir).isTrue();
        }
    }

    @Test
    void configuredSkipDirectories() {
        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setAdditionalSkipDirectories(List.of("vendor"));

        assertThat(ValidatorFileUtils.shouldSkipDirectory(root.resolve("vendor").toFile(), context(root, cfg))).isTrue();
    }

    @Test
    void linksAreLeftOutOfADirectory() throws Exception {
        write(root, "src/a.txt", "x");
        write(root, "b.txt", "x");
        link(root.resolve("link.txt"), root.resolve("b.txt"));
        link(root.resolve("link"), root.resolve("src"));

        assertThat(ValidatorFileUtils.listWithoutLinks(root.toFile()))
                .extracting(File::getName).containsExactlyInAnyOrder("src", "b.txt");
        assertThat(ValidatorFileUtils.listWithoutLinks(root.resolve("nope").toFile())).isNull();
    }

    @Test
    void nameThatJavaCantReadIsNotALink() {
        assertThat(ValidatorFileUtils.isLink(new File("a\0b"))).isFalse();
    }

    @Test
    void extensionMatching() {
        assertThat(ValidatorFileUtils.hasExtension("App.java", Set.of(".java", ".kt"))).isTrue();
        assertThat(ValidatorFileUtils.hasExtension("App.javax", Set.of(".java"))).isFalse();
    }

    @Test
    void uppercaseExtensionOfAFileMatches() {
        assertThat(ValidatorFileUtils.hasExtension("App.YML", Set.of(".yml", ".yaml"))).isTrue();
        assertThat(ValidatorFileUtils.hasExtension("Main.JAVA", Set.of(".java"))).isTrue();
        assertThat(ValidatorFileUtils.hasExtension("Main.JAVAX", Set.of(".java"))).isFalse();
    }

    @Test
    void mixedCaseExtensionAndShorterPath() {
        assertThat(ValidatorFileUtils.hasExtension("App.YmL", Set.of(".yml", ".yaml"))).isTrue();
        assertThat(ValidatorFileUtils.hasExtension("App.yml", Set.of(".YmL"))).isTrue();
        assertThat(ValidatorFileUtils.hasExtension("a.j", Set.of(".java"))).isFalse();
        assertThat(ValidatorFileUtils.hasExtension("", Set.of(".java"))).isFalse();
    }

    @Test
    void uppercaseExtensionInTheSettingsMatches() {
        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setAdditionalScannedExtensions(List.of(".TPL"));
        Set<String> extensions = HygieneConfiguration.merge(Set.of(".java"), cfg.getAdditionalScannedExtensions());

        assertThat(ValidatorFileUtils.hasExtension("mail.tpl", extensions)).isTrue();
        assertThat(ValidatorFileUtils.hasExtension("mail.TPL", extensions)).isTrue();
    }

    @Test
    void minifiedScriptIsBundledInAnyCase() {
        assertThat(ValidatorFileUtils.isBundledScript("app.min.js", "a=1")).isTrue();
        assertThat(ValidatorFileUtils.isBundledScript("APP.MIN.JS", "a=1")).isTrue();
        assertThat(ValidatorFileUtils.isBundledScript("APP.JS", "a=1")).isFalse();
    }

    @Test
    void readLinesOfMissingFileIsEmpty() {
        assertThat(ValidatorFileUtils.readLinesSilently(root.resolve("nope.txt").toFile())).isEmpty();
    }

    @Test
    void readLinesOfBinaryFileIsEmpty() throws Exception {
        Path bin = root.resolve("blob.bin");
        Files.write(bin, new byte[]{(byte) 0xC3, (byte) 0x28, (byte) 0xFF, 0x00});

        assertThat(ValidatorFileUtils.readLinesSilently(bin.toFile())).isEmpty();
    }

    @Test
    void gitignoreLines() throws Exception {
        assertThat(ValidatorFileUtils.readGitignoreLines(root.toFile())).isEmpty();

        write(root, ".gitignore", "target/\n*.log\n");
        assertThat(ValidatorFileUtils.readGitignoreLines(root.toFile())).containsExactly("target/", "*.log");
    }

    @Test
    void relativePathUsesForwardSlashes() {
        assertThat(ValidatorFileUtils.relativePath(root.toFile(), root.resolve("src/main/A.java").toFile()))
                .isEqualTo("src/main/A.java");
    }

    @Test
    void testSourceDirectoriesAtAnyDepth() {
        assertThat(ValidatorFileUtils.isTestSourceDirectory(root.toFile(), root.resolve("src/test").toFile())).isTrue();
        assertThat(ValidatorFileUtils.isTestSourceDirectory(root.toFile(), root.resolve("src/test/java").toFile())).isTrue();
        assertThat(ValidatorFileUtils.isTestSourceDirectory(root.toFile(), root.resolve("module-a/src/test").toFile())).isTrue();
        assertThat(ValidatorFileUtils.isTestSourceDirectory(root.toFile(), root.resolve("src/main").toFile())).isFalse();
        assertThat(ValidatorFileUtils.isTestSourceDirectory(root.toFile(), root.resolve("src/testing").toFile())).isFalse();
    }

    @Test
    void readLinesOfLatin1File() throws Exception {
        Path properties = root.resolve("app.properties");
        Files.write(properties, "# Pr\u00fcfung\ndb.password=hunter2hunter2\n"
                .getBytes(StandardCharsets.ISO_8859_1));

        assertThat(ValidatorFileUtils.readLinesSilently(properties.toFile()))
                .containsExactly("# Pr\uFFFDfung", "db.password=hunter2hunter2");
    }
}
