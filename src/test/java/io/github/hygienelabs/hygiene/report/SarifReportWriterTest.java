package io.github.hygienelabs.hygiene.report;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SarifReportWriterTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    Path root;

    private JsonNode sarif(List<Finding> findings) throws Exception {
        return sarif(findings, root.toFile(), root.toFile());
    }

    private JsonNode sarif(List<Finding> findings, File projectRoot, File sourceRoot) throws Exception {
        return MAPPER.readTree(SarifReportWriter.toSarif(findings, "0.5.0", projectRoot, sourceRoot));
    }

    private static Finding secret(String path, int line) {
        return Finding.of(Severity.ERROR, "HardcodedSecretValidator", "Potential hardcoded secret",
                "HM-SEC-001", FindingLocation.at(path, line));
    }

    @Test
    void emptyRunIsValidSarif() throws Exception {
        JsonNode doc = sarif(List.of());

        assertThat(doc.get("version").asText()).isEqualTo("2.1.0");
        assertThat(doc.get("$schema").asText()).contains("sarif-schema-2.1.0");
        JsonNode run = doc.get("runs").get(0);
        assertThat(run.at("/tool/driver/name").asText()).isEqualTo("HygieneMojo");
        assertThat(run.at("/tool/driver/version").asText()).isEqualTo("0.5.0");
        assertThat(run.at("/tool/driver/rules")).isEmpty();
        assertThat(run.get("results")).isEmpty();
    }

    @Test
    void resultCarriesRuleLevelMessageAndRegion() throws Exception {
        JsonNode result = sarif(List.of(secret("src/main/resources/app.properties", 42)))
                .at("/runs/0/results/0");

        assertThat(result.get("ruleId").asText()).isEqualTo("HM-SEC-001");
        assertThat(result.get("ruleIndex").asInt()).isZero();
        assertThat(result.get("level").asText()).isEqualTo("error");
        assertThat(result.at("/message/text").asText()).isEqualTo("Potential hardcoded secret");
        JsonNode physical = result.at("/locations/0/physicalLocation");
        assertThat(physical.at("/artifactLocation/uri").asText()).isEqualTo("src/main/resources/app.properties");
        assertThat(physical.at("/artifactLocation/uriBaseId").asText()).isEqualTo("%SRCROOT%");
        assertThat(physical.at("/region/startLine").asInt()).isEqualTo(42);
        assertThat(physical.at("/region/endLine").asInt()).isEqualTo(42);
    }

    @Test
    void severitiesMapToSarifLevels() throws Exception {
        JsonNode results = sarif(List.of(
                Finding.of(Severity.ERROR, "V", "e", "HM-DEP-001"),
                Finding.of(Severity.WARNING, "V", "w", "HM-DEP-004"),
                Finding.of(Severity.INFO, "V", "i", "HM-SRC-003")
        )).at("/runs/0/results");

        assertThat(results).extracting(r -> r.get("level").asText()).containsExactly("error", "warning", "note");
    }

    @Test
    void rulesAreDeduplicatedAndIndexed() throws Exception {
        JsonNode run = sarif(List.of(
                secret("a.properties", 1),
                Finding.of(Severity.WARNING, "LargeFileValidator", "big", "HM-BLD-002", FindingLocation.file("x.bin")),
                secret("b.properties", 2)
        )).at("/runs/0");

        JsonNode rules = run.at("/tool/driver/rules");
        assertThat(rules).extracting(r -> r.get("id").asText()).containsExactly("HM-SEC-001", "HM-BLD-002");
        assertThat(rules.get(0).get("name").asText()).isEqualTo("HardcodedSecret");
        assertThat(rules.get(0).get("helpUri").asText())
                .isEqualTo("https://github.com/HygieneLabs/hygieneMojo/blob/main/docs/rules/HM-SEC-001.md");
        assertThat(rules.get(0).at("/defaultConfiguration/level").asText()).isEqualTo("error");
        assertThat(rules.get(1).at("/shortDescription/text").asText()).isNotBlank();
        assertThat(run.get("results")).extracting(r -> r.get("ruleIndex").asInt()).containsExactly(0, 1, 0);
    }

    @Test
    void eachRuleHasThePageItLinksTo() {
        assertThat(SarifReportWriter.RULES.keySet())
                .allSatisfy(id -> assertThat(Path.of("docs", "rules", id + ".md")).isRegularFile());
    }

    @Test
    void wholeFileLocationHasNoRegion() throws Exception {
        JsonNode physical = sarif(List.of(
                Finding.of(Severity.ERROR, "SensitiveFileValidator", "x", "HM-SEC-003", FindingLocation.file(".env"))
        )).at("/runs/0/results/0/locations/0/physicalLocation");

        assertThat(physical.at("/artifactLocation/uri").asText()).isEqualTo(".env");
        assertThat(physical.has("region")).isFalse();
    }

    @Test
    void findingWithoutLocationFallsBackToPom() throws Exception {
        JsonNode result = sarif(List.of(Finding.of(Severity.WARNING, "FileExistenceValidator", "README not found", "HM-GOV-001")))
                .at("/runs/0/results/0");

        assertThat(result.at("/locations/0/physicalLocation/artifactLocation/uri").asText()).isEqualTo("pom.xml");
    }

    @Test
    void modulePathsAreRelativeToReactorRoot() throws Exception {
        File module = root.resolve("module-b").toFile();

        JsonNode result = sarif(List.of(
                Finding.of(Severity.ERROR, "SnapshotDependencyValidator", "x", "HM-DEP-001", FindingLocation.at("pom.xml", 12))
        ), module, root.toFile()).at("/runs/0/results/0");

        assertThat(result.at("/locations/0/physicalLocation/artifactLocation/uri").asText()).isEqualTo("module-b/pom.xml");
    }

    @Test
    void backslashPathsAndSpecialCharactersStayValid() throws Exception {
        JsonNode result = sarif(List.of(
                Finding.of(Severity.ERROR, "V", "quote \" backslash \\ tab \t done", "HM-SEC-001",
                        FindingLocation.at("src\\main\\my resources\\app.properties", 3))
        )).at("/runs/0/results/0");

        assertThat(result.at("/message/text").asText()).isEqualTo("quote \" backslash \\ tab \t done");
        assertThat(result.at("/locations/0/physicalLocation/artifactLocation/uri").asText())
                .isEqualTo("src/main/my%20resources/app.properties");
    }

    @Test
    void srcRootBaseIdIsAbsoluteDirectoryUri() throws Exception {
        String uri = sarif(List.of()).at("/runs/0/originalUriBaseIds/%SRCROOT%/uri").asText();

        assertThat(uri).startsWith("file:").endsWith("/");
    }

    @Test
    void unknownRuleIdStillProducesRule() throws Exception {
        JsonNode rule = sarif(List.of(Finding.of(Severity.WARNING, "CustomValidator", "x")))
                .at("/runs/0/tool/driver/rules/0");

        assertThat(rule.get("id").asText()).isEqualTo("CustomValidator");
        assertThat(rule.at("/defaultConfiguration/level").asText()).isEqualTo("warning");
    }

    @Test
    void writeCreatesMissingBuildDirectory() throws Exception {
        File target = root.resolve("fresh/target").toFile();

        SarifReportWriter.write(List.of(secret("a.properties", 1)), "0.5.0", target, root.toFile(), root.toFile(),
                new SystemStreamLog());

        Path written = target.toPath().resolve(SarifReportWriter.REPORT_FILENAME);
        assertThat(written).exists();
        assertThat(MAPPER.readTree(Files.readString(written)).at("/runs/0/results")).hasSize(1);
    }

    @Test
    void builtInRuleCarriesItsPageAsHelp() throws Exception {
        JsonNode rule = sarif(List.of(secret("a.properties", 1))).at("/runs/0/tool/driver/rules/0");

        assertThat(rule.at("/help/text").asText()).isNotBlank();
        String markdown = rule.at("/help/markdown").asText();
        assertThat(markdown).contains("HM-SEC-001");
        assertThat(markdown).doesNotContain("](../");
        assertThat(markdown).contains("https://github.com/HygieneLabs/hygieneMojo/blob/main/docs/");
    }

    @Test
    void customRuleGetsNoHelp() throws Exception {
        JsonNode rule = sarif(List.of(Finding.of(Severity.WARNING, "CustomValidator", "x")))
                .at("/runs/0/tool/driver/rules/0");

        assertThat(rule.has("help")).isFalse();
    }
}
