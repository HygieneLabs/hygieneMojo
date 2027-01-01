package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.project;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static io.github.hygienelabs.hygiene.validator.JarContentsTest.jar;
import static io.github.hygienelabs.hygiene.validator.JarContentsTest.library;
import static io.github.hygienelabs.hygiene.validator.JarContentsTest.properties;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class SbomContentValidatorTest {

    private static final String PARSER = "{\"purl\":\"pkg:maven/com.example/parser@1.4.0?type=jar\"}";

    @TempDir
    Path root;

    private final HygieneConfiguration cfg = new HygieneConfiguration();
    private MavenProject project;

    @BeforeEach
    void enable() {
        cfg.setValidateSbom(true);
        project = project(root);
    }

    private List<Finding> findings() {
        return new SbomContentValidator().validate(context(project, cfg));
    }

    private List<String> messages() {
        return findings().stream().map(Finding::message).toList();
    }

    private Path build(String name, byte[] jar) throws IOException {
        Files.createDirectories(root.resolve("target"));
        return Files.write(root.resolve("target").resolve(name), jar);
    }

    private void sbom(String components) throws IOException {
        write(root, "target/bom.json", "{\"bomFormat\":\"CycloneDX\",\"components\":[" + components + "]}");
    }

    private Artifact artifact(String classifier, Path file) {
        Artifact artifact = new DefaultArtifact("com.example", "demo", "1.0.0", null, "jar", classifier, new DefaultArtifactHandler("jar"));
        artifact.setFile(file.toFile());
        return artifact;
    }

    @Test
    void theFinishedJarIsFoundInAConfiguredBuildDirectory() throws Exception {
        project.getBuild().setDirectory(root.resolve("out").toString());
        Files.createDirectories(root.resolve("out"));
        Files.write(
                root.resolve("out/demo-1.0.0.jar"),
                jar("BOOT-INF/lib/cache-2.1.0.jar", library("com.example", "cache", "2.1.0")));
        write(root, "out/bom.json", "{\"bomFormat\":\"CycloneDX\",\"components\":[" + PARSER + "]}");

        assertThat(messages()).anyMatch(message -> message.contains("cache") && message.contains("out/bom.json"));
    }

    @Test
    void aLibraryThatTheSbomDoesNotListIsReported() throws Exception {
        build("demo-1.0.0.jar", jar(
                properties("com.example", "parser"), "version=1.4.0",
                properties("com.example", "cache"), "version=2.1.0"));
        sbom(PARSER);

        assertThat(findings()).singleElement().satisfies(finding -> {
            assertThat(finding.ruleId()).isEqualTo("HM-GOV-007");
            assertThat(finding.severity()).isEqualTo(Severity.WARNING);
            assertThat(finding.message()).isEqualTo(
                    "demo-1.0.0.jar contains com.example:cache 2.1.0, but target/bom.json doesn't list it");
        });
    }

    @Test
    void anotherVersionIsReported() throws Exception {
        build("demo-1.0.0.jar", library("com.example", "parser", "1.5.0"));
        sbom(PARSER);

        assertThat(messages()).containsExactly("demo-1.0.0.jar contains com.example:parser 1.5.0, but target/bom.json lists 1.4.0");
    }

    @Test
    void saysWhichJarInsideHasTheLibrary() throws Exception {
        build("demo-1.0.0.jar", jar("BOOT-INF/lib/client.jar", library("com.example", "queue", "4.0.5")));
        sbom(PARSER);

        assertThat(messages()).containsExactly("demo-1.0.0.jar contains com.example:queue 4.0.5 (inside BOOT-INF/lib/client.jar),"
                + " but target/bom.json doesn't list it");
    }

    @Test
    void aLibraryInsideTheJarOfSomebodyElseIsOnlyAnInfo() throws Exception {
        byte[] client = jar(
                properties("org.example", "client"), "version=3.0.0",
                properties("org.example", "queue"), "version=4.0.5",
                properties("com.example", "parser"), "version=1.0.0");
        build("demo-1.0.0.jar", jar("BOOT-INF/lib/client-3.0.0.jar", client));
        sbom(PARSER);

        assertThat(findings()).extracting(Finding::severity, Finding::message).containsExactlyInAnyOrder(
                // the jar itself is a normal dependency
                tuple(Severity.WARNING, "demo-1.0.0.jar contains org.example:client 3.0.0 (inside BOOT-INF/lib/client-3.0.0.jar),"
                        + " but target/bom.json doesn't list it"),
                tuple(Severity.INFO, "demo-1.0.0.jar contains org.example:queue 4.0.5 (inside BOOT-INF/lib/client-3.0.0.jar),"
                        + " but target/bom.json doesn't list it"),
                tuple(Severity.INFO, "demo-1.0.0.jar contains com.example:parser 1.0.0 (inside BOOT-INF/lib/client-3.0.0.jar),"
                        + " but target/bom.json lists 1.4.0"));
    }

    @Test
    void aLibraryInsideTheJarOfAnotherModuleStaysAWarning() throws Exception {
        String group = project.getGroupId();
        build("demo-1.0.0.jar", jar("lib/shop-core-1.0.0.jar", jar(
                properties(group, "shop-core"), "version=1.0.0",
                properties("org.example", "queue"), "version=4.0.5")));
        sbom("{\"group\":\"" + group + "\",\"name\":\"shop-core\",\"version\":\"1.0.0\"}");

        assertThat(findings()).singleElement().satisfies(finding -> {
            assertThat(finding.severity()).isEqualTo(Severity.WARNING);
            assertThat(finding.message()).contains("org.example:queue 4.0.5");
        });
    }

    @Test
    void theWarningWinsWhenALibraryIsInTwoPlaces() throws Exception {
        byte[] client = jar(
                properties("org.example", "client"), "version=3.0.0",
                properties("org.example", "queue"), "version=4.0.5");
        String own = properties("org.example", "queue");
        sbom("{\"group\":\"org.example\",\"name\":\"client\",\"version\":\"3.0.0\"}");

        for (byte[] jar : List.of(
                jar("lib/client-3.0.0.jar", client, own, "version=4.0.5"),
                jar(own, "version=4.0.5", "lib/client-3.0.0.jar", client))) {
            build("demo-1.0.0.jar", jar);

            assertThat(findings()).extracting(Finding::severity, Finding::message).containsExactly(
                    tuple(Severity.WARNING, "demo-1.0.0.jar contains org.example:queue 4.0.5, but target/bom.json doesn't list it"));
        }
    }

    @Test
    void aJarThatMatchesPasses() throws Exception {
        build("demo-1.0.0.jar", jar(
                "com/example/App.class", "",
                properties("com.example", "demo"), "version=1.0.0",
                properties("com.example", "parser"), "version=1.4.0",
                "lib/parser.jar", library("com.example", "parser", "1.4.0")));
        sbom(PARSER);

        assertThat(findings()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "1.4.0-20261226.101112-3 | 1.4.0-SNAPSHOT",
            "1.4.0-SNAPSHOT | 1.4.0-20261226.101112-3",
            "${revision} | 1.4.0"
    })
    void versionsThatCannotDifferPass(String inJar, String inSbom) throws Exception {
        build("demo-1.0.0.jar", library("com.example", "parser", inJar));
        sbom("{\"group\":\"com.example\",\"name\":\"parser\",\"version\":\"" + inSbom + "\"}");

        assertThat(findings()).isEmpty();
    }

    @Test
    void anSbomWithoutTheVersionPasses() throws Exception {
        build("demo-1.0.0.jar", library("com.example", "parser", "1.4.0"));
        sbom("{\"group\":\"com.example\",\"name\":\"parser\"}");

        assertThat(findings()).isEmpty();
    }

    @Test
    void theSameLibraryIsReportedOnce() throws Exception {
        build("demo-1.0.0.jar", jar(
                "lib/a.jar", library("com.example", "cache", "2.1.0"),
                "lib/b.jar", library("com.example", "cache", "2.1.0"),
                "lib/c.jar", library("com.example", "cache", "3.0.0")));
        sbom(PARSER);

        assertThat(messages()).hasSize(2)
                .anyMatch(message -> message.contains("cache 2.1.0 (inside lib/a.jar)"))
                .anyMatch(message -> message.contains("cache 3.0.0 (inside lib/c.jar)"));
    }

    @Test
    @SuppressWarnings("deprecation") // plugins attach through MavenProjectHelper, which needs a running maven
    void theJarsOfTheBuildAreUsed() throws Exception {
        project.setArtifact(artifact(null, build("main.jar", library("com.example", "a", "1"))));
        project.addAttachedArtifact(artifact("exec", build("exec.jar", library("com.example", "b", "1"))));
        project.addAttachedArtifact(artifact("sources", build("sources.jar", library("com.example", "c", "1"))));
        project.addAttachedArtifact(artifact("cyclonedx", write(root, "target/other.json", "{}")));
        // an old one, this build wrote another file
        build("demo-1.0.0.jar", library("com.example", "d", "1"));
        sbom(PARSER);

        assertThat(messages()).hasSize(2)
                .anyMatch(message -> message.startsWith("main.jar contains com.example:a 1"))
                .anyMatch(message -> message.startsWith("exec.jar contains com.example:b 1"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"app.jar", "app.war", "app.ear"})
    void findsTheFileOfAnEarlierBuild(String name) throws Exception {
        project.getBuild().setFinalName("app");
        build(name, library("com.example", "cache", "2.1.0"));
        sbom(PARSER);

        assertThat(messages()).singleElement().asString().startsWith(name + " contains com.example:cache 2.1.0");
    }

    @Test
    void doesNothingWithoutAJarOrAnSbomOrTheSetting() throws Exception {
        sbom(PARSER);
        assertThat(findings()).isEmpty();

        build("demo-1.0.0.jar", library("com.example", "cache", "2.1.0"));
        assertThat(findings()).hasSize(1);

        Files.delete(root.resolve("target/bom.json"));
        assertThat(findings()).isEmpty();

        sbom(PARSER);
        cfg.setValidateSbom(false);
        assertThat(findings()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "target/bom.xml | <bom><components><component/></components></bom>",
            "target/sbom.json | {\"spdxVersion\":\"SPDX-2.3\",\"packages\":[{\"name\":\"cache\"}]}",
            "target/bom.json | not json"
    })
    void saysWhenTheSbomCannotBeCompared(String path, String content) throws Exception {
        write(root, path, content);
        build("demo-1.0.0.jar", jar("com/example/App.class", ""));
        assertThat(findings()).isEmpty();

        build("demo-1.0.0.jar", library("com.example", "cache", "2.1.0"));
        assertThat(findings()).singleElement().satisfies(finding -> {
            assertThat(finding.severity()).isEqualTo(Severity.INFO);
            assertThat(finding.message()).startsWith("The libraries in demo-1.0.0.jar were not compared").endsWith(path);
        });
    }

    @Test
    void anXmlNextToTheJsonIsNoProblem() throws Exception {
        write(root, "target/bom.xml", "<bom/>");
        build("demo-1.0.0.jar", library("com.example", "parser", "1.4.0"));
        sbom(PARSER);

        assertThat(findings()).isEmpty();
    }

    @Test
    void aBrokenJarIsMentioned() throws Exception {
        write(root, "target/demo-1.0.0.jar", "not a jar");
        sbom(PARSER);

        assertThat(findings()).singleElement().satisfies(finding -> {
            assertThat(finding.severity()).isEqualTo(Severity.INFO);
            assertThat(finding.message()).contains("demo-1.0.0.jar", "could not be read");
        });
    }

    @Test
    void anSpdxSbomIsSkippedInsteadOfReported() throws Exception {
        build("demo-1.0.0.jar", library("com.example", "parser", "1.4.0"));
        write(root, "target/site/com.example_demo-1.0.0.spdx.json", "{\"packages\":[{\"name\":\"demo\"}]}");

        assertThat(findings()).isEmpty();
    }
}
