package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.Severity;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.model.PluginManagement;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.util.List;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.project;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

class JavaVersionConsistencyValidatorTest {

    @TempDir
    Path root;

    private final JavaVersionConsistencyValidator validator = new JavaVersionConsistencyValidator();

    private List<Finding> run(String... keyValues) {
        return runWithPlugin(null, keyValues);
    }

    private List<Finding> runWithPlugin(Plugin plugin, String... keyValues) {
        MavenProject project = project(root);
        if (plugin != null) {
            project.getBuild().addPlugin(plugin);
        }
        return run(project, keyValues);
    }

    private List<Finding> runWithManagedPlugin(Plugin plugin, String... keyValues) {
        MavenProject project = project(root);
        project.setPackaging("pom");
        PluginManagement management = new PluginManagement();
        management.addPlugin(plugin);
        project.getBuild().setPluginManagement(management);
        return run(project, keyValues);
    }

    private List<Finding> run(MavenProject project, String... keyValues) {
        for (int i = 0; i < keyValues.length; i += 2) {
            project.getProperties().setProperty(keyValues[i], keyValues[i + 1]);
        }
        return validator.validate(context(project));
    }

    @Test
    void anOlderImageInTheDockerfileIsReported() throws Exception {
        write(root, "Dockerfile", "FROM eclipse-temurin:17-jre\nCOPY target/app.jar /app.jar\n");

        assertThat(run("maven.compiler.release", "21")).singleElement().satisfies(finding -> {
            assertThat(finding.severity()).isEqualTo(Severity.WARNING);
            assertThat(finding.ruleId()).isEqualTo("HM-BLD-001");
            assertThat(finding.message()).contains("Java 17").contains("Java 21");
            assertThat(finding.location().filePath()).isEqualTo("Dockerfile");
        });
    }

    @Test
    void aJavaVersionFromAnArgDefaultIsRead() throws Exception {
        write(root, "Dockerfile", "ARG JAVA_VERSION=17\nFROM eclipse-temurin:${JAVA_VERSION}-jre\n");
        assertThat(run("maven.compiler.release", "21")).singleElement().satisfies(finding -> {
            assertThat(finding.message()).contains("Java 17").contains("Java 21");
            assertThat(finding.location().filePath()).isEqualTo("Dockerfile");
        });

        write(root, "Dockerfile", "ARG JAVA_VERSION=21\nFROM eclipse-temurin:${JAVA_VERSION}-jre\n");
        assertThat(run("maven.compiler.release", "21")).isEmpty();

        write(root, "Dockerfile", "ARG JAVA_VERSION\nFROM eclipse-temurin:${JAVA_VERSION}-jre\n");
        assertThat(run("maven.compiler.release", "21")).isEmpty();
    }

    @Test
    void aQuotedArgDefaultIsRead() throws Exception {
        write(root, "Dockerfile", "ARG JAVA_VERSION=\"17\"\nFROM eclipse-temurin:${JAVA_VERSION}-jre\n");
        assertThat(run("maven.compiler.release", "21")).singleElement()
                .satisfies(finding -> assertThat(finding.message()).contains("runs Java 17"));
    }

    @Test
    void anArgDefaultCanUseAnEarlierArg() throws Exception {
        write(
                root,
                "Dockerfile",
                "ARG JAVA_VERSION=17\nARG BASE_IMAGE=eclipse-temurin:${JAVA_VERSION}-jre\nFROM ${BASE_IMAGE}\n");
        assertThat(run("maven.compiler.release", "21")).singleElement()
                .satisfies(finding -> assertThat(finding.message()).contains("runs Java 17"));
    }

    @Test
    void adoptOpenJdkInTheImageNameIsJava11() throws Exception {
        write(root, "Dockerfile", "FROM adoptopenjdk-11:1.2\n");
        assertThat(run("maven.compiler.release", "21")).singleElement()
                .satisfies(finding -> assertThat(finding.message()).contains("runs Java 11"));
    }

    @Test
    void aDistrolessJavaVersionInTheImageNameIsRead() throws Exception {
        write(root, "Dockerfile", "FROM gcr.io/distroless/java17-debian12\n");
        assertThat(run("maven.compiler.release", "21")).singleElement()
                .satisfies(finding -> assertThat(finding.message()).contains("Java 17").contains("Java 21"));

        write(root, "Dockerfile", "FROM gcr.io/distroless/java21-debian12\n");
        assertThat(run("maven.compiler.release", "21")).isEmpty();
    }

    @Test
    void dockerfilesUnderSrcMainDockerAreRead() throws Exception {
        write(root, "src/main/docker/Dockerfile.jvm", "FROM eclipse-temurin:17-jre\n");
        assertThat(run("maven.compiler.release", "21")).singleElement().satisfies(finding -> {
            assertThat(finding.message()).contains("Java 17").contains("src/main/docker/Dockerfile.jvm");
            assertThat(finding.location().filePath()).isEqualTo("src/main/docker/Dockerfile.jvm");
        });

        write(root, "src/main/docker/Dockerfile.jvm", "FROM eclipse-temurin:21-jre\n");
        assertThat(run("maven.compiler.release", "21")).isEmpty();
    }

    @Test
    void alpineAndOracleLinuxTagsGiveNoWrongVersion() throws Exception {
        write(root, "Dockerfile", "FROM eclipse-temurin:21-jre-alpine3.19\n");
        assertThat(run("maven.compiler.release", "21")).isEmpty();

        write(root, "Dockerfile", "FROM ghcr.io/graalvm/graalvm-community:ol8-java17-22.3.3\n");
        assertThat(run("maven.compiler.release", "21")).isEmpty();
    }

    @Test
    void anImageOfTheSameOrANewerVersionIsLeftAlone() throws Exception {
        write(root, "Dockerfile", "FROM amazoncorretto:21-alpine\n");
        assertThat(run("maven.compiler.release", "21")).isEmpty();

        write(root, "Dockerfile", "FROM openjdk:25-jdk-slim\n");
        assertThat(run("maven.compiler.release", "21")).isEmpty();
    }

    @Test
    void anImageThatIsNoJdkIsLeftAlone() throws Exception {
        // nginx:1.25 has a number in its tag, and it is not a Java version
        write(root, "Dockerfile", "FROM nginx:1.25\n");

        assertThat(run("maven.compiler.release", "21")).isEmpty();
    }

    @Test
    void onlyTheLastStageOfTheDockerfileCounts() throws Exception {
        write(root, "Dockerfile", "FROM maven:3.9-eclipse-temurin-21 AS build\n"
                + "COPY . /src\n"
                + "FROM eclipse-temurin:17-jre\n");

        assertThat(run("maven.compiler.release", "21")).singleElement()
                .satisfies(finding -> assertThat(finding.message()).contains("Java 17"));
    }

    @Test
    void aDigestAfterTheTagIsNotReadAsAVersion() throws Exception {
        // the number in the digest is not a Java version, and a long one must not fail either
        write(root, "Dockerfile", "FROM eclipse-temurin:21-jre@sha256:3f1a9c2b7d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8\n");

        assertThat(run("maven.compiler.release", "21")).isEmpty();
    }

    @Test
    void aVersionThatIsNotAtTheStartOfTheTagIsNotRead() throws Exception {
        // alpine3.19 and ol8-java17-22.3.3 are not Java 3 and Java 8
        write(root, "Dockerfile", "FROM openjdk:alpine3.19\n");
        assertThat(run("maven.compiler.release", "21")).isEmpty();

        write(root, "Dockerfile", "FROM graalvm-ce:ol8-java17-22.3.3\n");
        assertThat(run("maven.compiler.release", "21")).isEmpty();
    }

    @Test
    void aVersionInTheImageNameIsUsedInsteadOfTheTag() throws Exception {
        // 1.20 is the version of the Red Hat image itself, and the image runs Java 17
        write(root, "Dockerfile", "FROM registry.access.redhat.com/ubi9/openjdk-17-runtime:1.20\n");
        assertThat(run("maven.compiler.release", "17")).isEmpty();

        write(root, "Dockerfile", "FROM registry.access.redhat.com/ubi9/openjdk-21:1.20\n");
        assertThat(run("maven.compiler.release", "21")).isEmpty();
    }

    @Test
    void anOlderVersionInTheImageNameIsReported() throws Exception {
        write(root, "Dockerfile", "FROM registry.access.redhat.com/ubi9/openjdk-17-runtime:1.20\n");

        assertThat(run("maven.compiler.release", "21")).singleElement()
                .satisfies(finding -> assertThat(finding.message()).contains("Java 17").contains("Java 21"));
    }

    @Test
    void aVersionInTheImageNameNeedsNoTag() throws Exception {
        write(root, "Dockerfile", "FROM registry.access.redhat.com/ubi9/openjdk-17-runtime\n");

        assertThat(run("maven.compiler.release", "21")).singleElement()
                .satisfies(finding -> assertThat(finding.message()).contains("Java 17"));
    }

    @Test
    void anImageWithoutATagOrAVersionInItsNameIsLeftAlone() throws Exception {
        write(root, "Dockerfile", "FROM eclipse-temurin\n");
        assertThat(run("maven.compiler.release", "21")).isEmpty();

        // the colon of a registry port is not a tag
        write(root, "Dockerfile", "FROM localhost:5000/eclipse-temurin\n");
        assertThat(run("maven.compiler.release", "21")).isEmpty();
    }

    @Test
    void aPlatformFlagBeforeTheImageIsSkipped() throws Exception {
        write(root, "Dockerfile", "FROM --platform=linux/amd64 eclipse-temurin:17-jre\n");

        assertThat(run("maven.compiler.release", "21")).singleElement()
                .satisfies(finding -> assertThat(finding.message()).contains("Java 17"));
    }

    @Test
    void aLastStageThatStartsFromAnEarlierStageIsResolved() throws Exception {
        write(root, "Dockerfile", "FROM eclipse-temurin:17-jre AS base\n"
                + "RUN echo build\n"
                + "FROM base\n");

        assertThat(run("maven.compiler.release", "21")).singleElement()
                .satisfies(finding -> assertThat(finding.message()).contains("Java 17"));
    }

    private static Xpp3Dom configuration(String... keyValues) {
        Xpp3Dom config = new Xpp3Dom("configuration");
        for (int i = 0; i < keyValues.length; i += 2) {
            Xpp3Dom child = new Xpp3Dom(keyValues[i]);
            child.setValue(keyValues[i + 1]);
            config.addChild(child);
        }
        return config;
    }

    private static Plugin compilerPlugin(String... keyValues) {
        Plugin plugin = new Plugin();
        plugin.setArtifactId("maven-compiler-plugin");
        plugin.setConfiguration(configuration(keyValues));
        return plugin;
    }

    @Test
    void compilerPluginReleaseAlonePasses() {
        assertThat(runWithPlugin(compilerPlugin("release", "17"))).isEmpty();
    }

    @Test
    void compilerPluginSourceAndTargetNormalizeLegacyVersions() {
        assertThat(runWithPlugin(compilerPlugin("source", " 1.8 ", "target", "8"))).isEmpty();
    }

    @Test
    void compilerPluginSourceTargetMismatchIsWarning() {
        assertThat(runWithPlugin(compilerPlugin("source", "17", "target", "21")))
                .singleElement().satisfies(f -> {
                    assertThat(f.severity()).isEqualTo(Severity.WARNING);
                    assertThat(f.ruleId()).isEqualTo("HM-BLD-001");
                    assertThat(f.message()).contains("maven-compiler-plugin.source=17", "maven-compiler-plugin.target=21");
                    assertThat(f.location().filePath()).isEqualTo("pom.xml");
                });
    }

    @Test
    void compilerPluginReleaseOverridesReleaseProperty() {
        assertThat(runWithPlugin(compilerPlugin("release", "21"),
                "maven.compiler.release", "17", "maven.compiler.source", "17", "maven.compiler.target", "17"))
                .hasSize(2)
                .allSatisfy(f -> assertThat(f.message()).contains("maven-compiler-plugin.release=21"));
    }

    @Test
    void compilerPluginOverridesSourceAndTargetIndependently() {
        assertThat(runWithPlugin(compilerPlugin("source", "21"),
                "maven.compiler.source", "17", "maven.compiler.target", "21")).isEmpty();
        assertThat(runWithPlugin(compilerPlugin("target", "21"),
                "maven.compiler.source", "21", "maven.compiler.target", "17")).isEmpty();
    }

    @Test
    void compilerPluginOverrideMustNotReportTheIgnoredProperty() {
        assertThat(runWithPlugin(compilerPlugin("release", "21"),
                "maven.compiler.release", "17", "maven.compiler.source", "21", "maven.compiler.target", "21"))
                .isEmpty();
    }

    @Test
    void blankCompilerPluginVersionFallsBackToProperty() {
        assertThat(runWithPlugin(compilerPlugin("source", " ", "target", "21"),
                "maven.compiler.source", "17")).singleElement()
                .satisfies(f -> assertThat(f.message()).contains("maven.compiler.source=17", "maven-compiler-plugin.target=21"));
    }

    @Test
    void ignoresExecutionSpecificCompilerVersions() {
        Plugin plugin = compilerPlugin("release", "17");
        PluginExecution execution = new PluginExecution();
        execution.setId("module-info");
        execution.setConfiguration(configuration("release", "21", "source", "21", "target", "21"));
        plugin.addExecution(execution);
        assertThat(runWithPlugin(plugin, "maven.compiler.source", "17", "maven.compiler.target", "17"))
                .isEmpty();

        plugin.setConfiguration(null);
        assertThat(runWithPlugin(plugin)).isEmpty();
    }

    private static Plugin compilerExecution(String... keyValues) {
        Plugin plugin = compilerPlugin();
        PluginExecution execution = new PluginExecution();
        execution.setId("default-compile");
        execution.setConfiguration(configuration(keyValues));
        plugin.addExecution(execution);
        return plugin;
    }

    @ParameterizedTest
    @ValueSource(strings = {"release", "source", "target"})
    void executionVersionAlonePasses(String parameter) {
        assertThat(runWithPlugin(compilerExecution(parameter, "17"))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"release", "source", "target"})
    void managedCompilerVersionAlonePasses(String parameter) {
        assertThat(runWithManagedPlugin(compilerPlugin(parameter, "17"))).isEmpty();
    }

    @Test
    void managedExecutionVersionAlonePasses() {
        assertThat(runWithManagedPlugin(compilerExecution("release", "17"))).isEmpty();
    }

    @Test
    void blankOrUnrelatedExecutionSettingsStillGiveInfo() {
        Plugin plugin = compilerExecution("release", " ", "encoding", "UTF-8", "source", "");
        plugin.addExecution(new PluginExecution());
        assertThat(runWithPlugin(plugin)).singleElement().satisfies(f -> assertThat(f.severity()).isEqualTo(Severity.INFO));
        assertThat(runWithManagedPlugin(plugin)).singleElement().satisfies(f -> assertThat(f.severity()).isEqualTo(Severity.INFO));
    }

    @Test
    void blankOrUnrelatedManagedSettingsStillGiveInfo() {
        assertThat(runWithManagedPlugin(compilerPlugin("target", " ", "encoding", "UTF-8")))
                .singleElement().satisfies(f -> assertThat(f.severity()).isEqualTo(Severity.INFO));
    }

    @Test
    void ignoresExecutionsAndManagedVersionsOfOtherPlugins() {
        Plugin other = compilerExecution("release", "17");
        other.setGroupId("com.example");
        assertThat(runWithPlugin(other)).singleElement().satisfies(f -> assertThat(f.severity()).isEqualTo(Severity.INFO));
        assertThat(runWithManagedPlugin(other)).singleElement().satisfies(f -> assertThat(f.severity()).isEqualTo(Severity.INFO));
    }

    @Test
    void executionAndManagedVersionsDoNotCreateOrHideWarnings() {
        Plugin execution = compilerExecution("release", "21");
        Plugin managed = compilerPlugin("release", "21");
        assertThat(runWithPlugin(execution, "maven.compiler.source", "17", "maven.compiler.target", "17"))
                .isEmpty();
        assertThat(runWithManagedPlugin(managed, "maven.compiler.source", "17", "maven.compiler.target", "17"))
                .isEmpty();
        assertThat(runWithPlugin(execution, "maven.compiler.source", "17", "maven.compiler.target", "21"))
                .singleElement().satisfies(f -> assertThat(f.severity()).isEqualTo(Severity.WARNING));
        assertThat(runWithManagedPlugin(managed, "maven.compiler.source", "17", "maven.compiler.target", "21"))
                .singleElement().satisfies(f -> assertThat(f.severity()).isEqualTo(Severity.WARNING));
    }

    @Test
    void ignoresOtherCompilerPluginGroups() {
        Plugin other = compilerPlugin("release", "17");
        other.setGroupId("com.example");
        assertThat(runWithPlugin(other)).singleElement().satisfies(f -> assertThat(f.severity()).isEqualTo(Severity.INFO));
    }

    @Test
    void noVersionPropertiesIsInfo() {
        assertThat(run()).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.INFO);
            assertThat(f.ruleId()).isEqualTo("HM-BLD-001");
        });
    }

    @Test
    void matchingSourceAndTargetPass() {
        assertThat(run("maven.compiler.source", "17", "maven.compiler.target", "17")).isEmpty();
    }

    @Test
    void releaseAlonePasses() {
        assertThat(run("maven.compiler.release", "21")).isEmpty();
    }

    @Test
    void sourceTargetMismatchIsWarning() {
        assertThat(run("maven.compiler.source", "17", "maven.compiler.target", "21"))
                .singleElement()
                .satisfies(f -> {
                    assertThat(f.severity()).isEqualTo(Severity.WARNING);
                    assertThat(f.message()).contains("maven.compiler.source=17", "maven.compiler.target=21");
                });
    }

    @Test
    void releaseDisagreeingWithSourceAndTargetGivesTwoWarnings() {
        assertThat(run("maven.compiler.release", "21",
                "maven.compiler.source", "17", "maven.compiler.target", "17"))
                .hasSize(2)
                .allSatisfy(f -> assertThat(f.message()).contains("maven.compiler.release=21"));
    }

    @Test
    void javaVersionMismatchIsWarning() {
        assertThat(run("java.version", "17", "maven.compiler.source", "21", "maven.compiler.target", "21"))
                .hasSize(2)
                .allSatisfy(f -> assertThat(f.message()).contains("java.version=17"));
    }

    @Test
    void javaVersionDisagreeingWithReleaseIsWarning() {
        assertThat(run("java.version", "17", "maven.compiler.release", "21"))
                .singleElement()
                .satisfies(f -> {
                    assertThat(f.severity()).isEqualTo(Severity.WARNING);
                    assertThat(f.message()).contains("java.version=17", "maven.compiler.release=21");
                });
        assertThat(run("java.version", "1.8", "maven.compiler.release", "8")).isEmpty();
    }

    @Test
    void legacyOneDotEightIsNormalized() {
        assertThat(run("maven.compiler.source", "1.8", "maven.compiler.target", "8")).isEmpty();
    }

    @Test
    void findingPointsAtPom() {
        assertThat(run()).singleElement()
                .satisfies(f -> assertThat(f.location().filePath()).isEqualTo("pom.xml"));
    }
}
