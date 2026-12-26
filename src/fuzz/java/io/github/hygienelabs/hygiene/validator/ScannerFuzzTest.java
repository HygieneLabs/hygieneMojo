package io.github.hygienelabs.hygiene.validator;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import io.github.hygienelabs.hygiene.json.Json;
import io.github.hygienelabs.hygiene.json.JsonReader;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;

// a single strange line in a repository must not stop the build of somebody else, or make it hang
class ScannerFuzzTest {

    private static final Duration LIMIT = Duration.ofSeconds(2);

    @FuzzTest(maxDuration = "2m")
    void scansAnyLineForSecrets(FuzzedDataProvider data) {
        String file = data.pickValue(List.of("App.java", "app.js", "app.yml", ".env", ".npmrc", "config.json"));
        String nextLine = data.consumeString(50);
        boolean inTextBlock = data.consumeBoolean();
        String line = data.consumeRemainingAsString();
        assertTimeout(LIMIT, () -> SecretPatterns.match(file, line, nextLine, inTextBlock));
    }

    @FuzzTest(maxDuration = "2m")
    void readsAnyGitignore(FuzzedDataProvider data) {
        String path = data.consumeString(60);
        List<String> lines = data.consumeRemainingAsString().lines().toList();
        assertTimeout(LIMIT, () -> GitignorePatterns.parse(lines).isIgnored(path));
    }

    @FuzzTest(maxDuration = "2m")
    void removesOnlyComments(FuzzedDataProvider data) {
        String text = data.consumeRemainingAsString();
        JsonComments.remove(text);
        String json = "[" + Json.quote(text) + ", /* x */ 1,] // y";
        assertThat(JsonReader.parse(JsonComments.remove(json))).isEqualTo(List.of(text, 1L));
    }

    @FuzzTest(maxDuration = "2m")
    void readsAnySbom(FuzzedDataProvider data) {
        String component = Json.quote(data.consumeString(60));
        String text = data.consumeRemainingAsString();
        SbomComponents.read("{\"components\":[{\"purl\":" + component + "}]}");
        try {
            SbomComponents.read(text);
        } catch (IllegalStateException e) {
            // no JSON
        }
    }

    @FuzzTest(maxDuration = "2m")
    void readsADamagedJarInsideOfAJar(FuzzedDataProvider data) throws IOException {
        String properties = "META-INF/maven/com.example/parser/pom.properties";
        // random bytes are never a jar, so this breaks a good one
        byte[] damaged = jar(Map.of(
                "lib/a.jar", jar(Map.of(properties, "version=1.4.0".getBytes(UTF_8))), properties, new byte[0]));
        while (data.remainingBytes() > 0) {
            damaged[data.consumeInt(0, damaged.length - 1)] = data.consumeByte();
        }

        Path jar = Files.createTempFile("fuzz", ".jar");
        try {
            Files.write(jar, jar(Map.of("lib/damaged.jar", damaged, properties, "version=2.0.0".getBytes(UTF_8))));
            assertTimeout(LIMIT, () -> assertThat(JarContents.libraries(jar.toFile()))
                    .contains(new JarContents.Library("com.example:parser", "2.0.0", null)));
        } finally {
            Files.delete(jar);
        }
    }

    private static byte[] jar(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> entry : new TreeMap<>(entries).entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
            }
        }
        return bytes.toByteArray();
    }
}
