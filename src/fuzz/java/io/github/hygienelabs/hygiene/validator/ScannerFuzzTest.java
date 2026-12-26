package io.github.hygienelabs.hygiene.validator;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import io.github.hygienelabs.hygiene.json.Json;
import io.github.hygienelabs.hygiene.json.JsonReader;

import java.time.Duration;
import java.util.List;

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
    void findsHelpersInAnyCode(FuzzedDataProvider data) {
        String code = data.consumeRemainingAsString();
        assertTimeout(LIMIT, () -> new NewHelpers(code).helpers());
        assertTimeout(LIMIT, () -> new NewHelpers("import java.util.*; static " + code + ") {").helpers());
    }

    @FuzzTest(maxDuration = "2m")
    void removesOnlyComments(FuzzedDataProvider data) {
        String text = data.consumeRemainingAsString();
        JsonComments.remove(text);
        String json = "[" + Json.quote(text) + ", /* x */ 1,] // y";
        assertThat(JsonReader.parse(JsonComments.remove(json))).isEqualTo(List.of(text, 1L));
    }
}
