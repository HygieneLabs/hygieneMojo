package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.Severity;
import org.apache.maven.model.Build;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginManagement;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.util.List;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.dependency;
import static io.github.hygienelabs.hygiene.TestProjects.project;
import static org.assertj.core.api.Assertions.assertThat;

class DependencyVersionPinningValidatorTest {

    @TempDir
    Path root;

    private final DependencyVersionPinningValidator validator = new DependencyVersionPinningValidator();

    private List<Finding> run(Dependency... deps) {
        MavenProject project = project(root);
        for (Dependency d : deps) project.getModel().addDependency(d);
        return validator.validate(context(project));
    }

    @Test
    void pinnedVersionPasses() {
        assertThat(run(dependency("org.slf4j", "slf4j-api", "2.0.16"))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"[1.0,2.0)", "(,1.0]", "[1.5]", " [1.0,)"})
    void versionRangeIsError(String range) {
        assertThat(run(dependency("com.example", "lib", range))).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.ERROR);
            assertThat(f.ruleId()).isEqualTo("HM-DEP-002");
            assertThat(f.message()).contains("Version range");
        });
    }

    @Test
    void testLibraryInCompileScopeIsWarning() {
        assertThat(run(dependency("org.junit.jupiter", "junit-jupiter", "5.11.0", "compile")))
                .singleElement()
                .satisfies(f -> {
                    assertThat(f.severity()).isEqualTo(Severity.WARNING);
                    assertThat(f.ruleId()).isEqualTo("HM-DEP-003");
                    assertThat(f.message()).contains("Test library");
                });
    }

    @Test
    void testLibraryWithDefaultScopeIsWarning() {
        assertThat(run(dependency("org.mockito", "mockito-core", "5.0.0"))).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({
            "org.wiremock, wiremock",
            "com.tngtech.archunit, archunit-junit5",
            "org.spockframework, spock-core",
            "io.mockk, mockk-jvm",
            "com.squareup.okhttp3, mockwebserver",
            "io.projectreactor, reactor-test",
            "org.springframework.security, spring-security-test",
            "org.springframework.kafka, spring-kafka-test",
            "org.springframework.boot, spring-boot-starter-webmvc-test",
            "org.apache.maven.plugin-testing, maven-plugin-testing-harness"
    })
    void newTestLibrariesRequireTestScope(String group, String artifact) {
        assertThat(run(dependency(group, artifact, "1.0"))).extracting(Finding::ruleId).containsExactly("HM-DEP-003");
        assertThat(run(dependency(group, artifact, "1.0", "test"))).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "io.projectreactor, reactor-core",
            "com.squareup.okhttp3, okhttp",
            "org.springframework.kafka, spring-kafka",
            "io.mockkit, core",
            "com.example, spring-boot-starter-webmvc-test"
    })
    void productionLibrariesPass(String group, String artifact) {
        assertThat(run(dependency(group, artifact, "1.0"))).isEmpty();
    }

    @Test
    void testLibraryInTestScopePasses() {
        assertThat(run(dependency("org.assertj", "assertj-core", "3.27.0", "test"))).isEmpty();
    }

    @Test
    void providedScopePasses() {
        assertThat(run(dependency("junit", "junit", "4.13.2", "provided"))).isEmpty();
    }

    @Test
    void springBootStarterIsNotATestLibrary() {
        assertThat(run(dependency("org.springframework.boot", "spring-boot-starter-web", "3.4.0"))).isEmpty();
    }

    @Test
    void nullVersionAndGroupDoNotCrash() {
        assertThat(run(dependency(null, "odd", null))).isEmpty();
    }

    @Test
    void rangeAndCompileScopeTestLibReportBoth() {
        assertThat(run(dependency("org.hamcrest", "hamcrest", "[2.0,)")))
                .extracting(Finding::ruleId)
                .containsExactly("HM-DEP-002", "HM-DEP-003");
    }

    @Test
    void springBootTestInCompileScopeIsWarning() {
        assertThat(run(dependency("org.springframework.boot", "spring-boot-test", "3.4.0")))
                .singleElement()
                .satisfies(f -> assertThat(f.ruleId()).isEqualTo("HM-DEP-003"));
    }

    @Test
    void springBootStarterTestInCompileScopeIsWarning() {
        assertThat(run(dependency("org.springframework.boot", "spring-boot-starter-test", "3.5.0")))
                .singleElement()
                .satisfies(f -> assertThat(f.ruleId()).isEqualTo("HM-DEP-003"));
    }

    @Test
    void testcontainersInCompileScopeIsWarning() {
        assertThat(run(dependency("org.testcontainers", "testcontainers", "1.20.4")))
                .singleElement()
                .satisfies(f -> assertThat(f.ruleId()).isEqualTo("HM-DEP-003"));
    }

    @Test
    void restAssuredInCompileScopeIsWarning() {
        assertThat(run(dependency("io.rest-assured", "rest-assured", "5.5.0")))
                .singleElement()
                .satisfies(f -> assertThat(f.ruleId()).isEqualTo("HM-DEP-003"));
    }

    @Test
    void awaitilityInCompileScopeIsWarning() {
        assertThat(run(dependency("org.awaitility", "awaitility", "4.2.2")))
                .singleElement()
                .satisfies(f -> assertThat(f.ruleId()).isEqualTo("HM-DEP-003"));
    }

    @Test
    void h2InRuntimeScopePasses() {
        assertThat(run(dependency("com.h2database", "h2", "2.3.232", "runtime"))).isEmpty();
    }

    @Test
    void h2InCompileScopeIsWarning() {
        assertThat(run(dependency("com.h2database", "h2", "2.3.232")))
                .singleElement()
                .satisfies(f -> assertThat(f.ruleId()).isEqualTo("HM-DEP-003"));
    }

    @Test
    void versionRangeInPluginDependencyIsError() {
        MavenProject project = project(root);
        Build build = new Build();
        build.addPlugin(pluginWithDependency(dependency("com.example", "lib", "[1.0,2.0)")));
        project.getModel().setBuild(build);
        assertThat(validator.validate(context(project))).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.ERROR);
            assertThat(f.ruleId()).isEqualTo("HM-DEP-002");
            assertThat(f.message()).contains("Version range");
        });
    }

    @Test
    void unusedPluginManagementEntryIsWarning() {
        MavenProject project = project(root);
        Build build = new Build();
        PluginManagement management = new PluginManagement();
        Plugin plugin = new Plugin();
        plugin.setGroupId("org.apache.maven.plugins");
        plugin.setArtifactId("maven-surefire-plugin");
        plugin.setVersion("[3.0,4.0)");
        management.addPlugin(plugin);
        build.setPluginManagement(management);
        project.getModel().setBuild(build);
        assertThat(validator.validate(context(project))).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.WARNING);
            assertThat(f.ruleId()).isEqualTo("HM-DEP-002");
            assertThat(f.message()).contains("Version range");
        });
    }

    private static Plugin pluginWithDependency(Dependency dependency) {
        Plugin plugin = new Plugin();
        plugin.setGroupId("org.apache.maven.plugins");
        plugin.setArtifactId("maven-surefire-plugin");
        plugin.setVersion("3.2.5");
        plugin.addDependency(dependency);
        return plugin;
    }
}
