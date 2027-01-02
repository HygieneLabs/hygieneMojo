package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.InputLocation;
import org.apache.maven.model.InputSource;
import org.apache.maven.model.Model;
import org.apache.maven.model.Parent;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static io.github.hygienelabs.hygiene.TestProjects.dependency;
import static io.github.hygienelabs.hygiene.TestProjects.locationIn;
import static io.github.hygienelabs.hygiene.TestProjects.project;
import static org.assertj.core.api.Assertions.assertThat;

class PomLocationsTest {

    @TempDir
    Path root;

    @TempDir
    Path localRepository;

    private MavenProject project;
    private Model raw;

    @BeforeEach
    void setUp() {
        project = project(root);
        raw = new Model();
        project.setOriginalModel(raw);
        Parent parent = new Parent();
        parent.setGroupId("com.example");
        parent.setArtifactId("par");
        parent.setVersion("1.0");
        parent.setLocation("", locationIn(root.resolve("pom.xml"), 6));
        raw.setParent(parent);
    }

    private ValidationContext context(Path repository) {
        return ValidationContext.builder()
                .project(project)
                .configuration(new HygieneConfiguration())
                .localRepositoryDir(repository.toFile())
                .build();
    }

    private static Dependency declaredIn(Path pom, int line) throws Exception {
        Files.createDirectories(pom.getParent());
        Files.writeString(pom, "<project/>\n");
        Dependency dep = dependency("org.junit.jupiter", "junit-jupiter", "5.10.0");
        dep.setLocation("", locationIn(pom, line));
        return dep;
    }

    // maven 4 gives the place of a pom as a file uri, maven 3 as a path
    private static Dependency declaredInFileUri(Path pom, int line) throws Exception {
        Files.createDirectories(pom.getParent());
        Files.writeString(pom, "<project/>\n");
        Dependency dep = dependency("org.junit.jupiter", "junit-jupiter", "5.10.0");
        InputSource source = new InputSource();
        source.setLocation(pom.toUri().toString());
        dep.setLocation("", new InputLocation(line, 5, source));
        return dep;
    }

    @Test
    void parentFromTheLocalRepositoryPointsAtTheParentElement() throws Exception {
        Dependency dep = declaredIn(localRepository.resolve("com/example/par/1.0/par-1.0.pom"), 30);

        assertThat(PomLocations.of(context(localRepository), dep, "version")).isEqualTo(FindingLocation.at("pom.xml", 6));
    }

    @Test
    void localRepositoryInsideTheProjectIsStillOutsideTheRepository() throws Exception {
        // mvn -Dmaven.repo.local=.m2, as some ci setups do
        Dependency dep = declaredIn(root.resolve(".m2/com/example/par/1.0/par-1.0.pom"), 30);

        assertThat(PomLocations.of(context(root.resolve(".m2")), dep, "version")).isEqualTo(FindingLocation.at("pom.xml", 6));
    }

    @Test
    void parentInTheRepositoryKeepsItsFile() throws Exception {
        Dependency dep = declaredIn(root.resolve("parent/pom.xml"), 12);

        assertThat(PomLocations.of(context(localRepository), dep, "version")).isEqualTo(FindingLocation.at("parent/pom.xml", 12));
    }

    @Test
    void parentInTheRepositoryGivenAsAFileUriKeepsItsFile() throws Exception {
        Dependency dep = declaredInFileUri(root.resolve("parent/pom.xml"), 12);

        assertThat(PomLocations.of(context(localRepository), dep, "version")).isEqualTo(FindingLocation.at("parent/pom.xml", 12));
    }

    @Test
    void parentFromTheLocalRepositoryGivenAsAFileUriPointsAtTheParentElement() throws Exception {
        Dependency dep = declaredInFileUri(localRepository.resolve("com/example/par/1.0/par-1.0.pom"), 30);

        assertThat(PomLocations.of(context(localRepository), dep, "version")).isEqualTo(FindingLocation.at("pom.xml", 6));
    }

    @Test
    void parentFromTheLocalRepositoryWithoutAPlacePointsAtTheParentElement() throws Exception {
        // maven 4 gives only the name of a parent from the local repository, no place
        Dependency dep = dependency("org.junit.jupiter", "junit-jupiter", "5.10.0");
        InputSource source = new InputSource();
        source.setModelId("com.example:par:1.0");
        dep.setLocation("", new InputLocation(30, 5, source));

        assertThat(PomLocations.of(context(localRepository), dep, "version")).isEqualTo(FindingLocation.at("pom.xml", 6));
    }

    @Test
    void withoutTheLineOfTheParentTheWholePomIsMeant() throws Exception {
        raw.getParent().setLocation("", null);
        Dependency dep = declaredIn(localRepository.resolve("com/example/par/1.0/par-1.0.pom"), 30);

        assertThat(PomLocations.of(context(localRepository), dep, "version")).isEqualTo(FindingLocation.file("pom.xml"));
    }

    @Test
    void moduleUnderAParentInTheRepositoryPointsAtTheTopPom() throws Exception {
        // external parent <- pom.xml of the repository <- module/pom.xml
        MavenProject external = new MavenProject();
        Path externalPom = localRepository.resolve("com/example/par/1.0/par-1.0.pom");
        Dependency dep = declaredIn(externalPom, 30);
        external.setFile(externalPom.toFile());
        project.setParent(external);

        MavenProject module = project(root.resolve("module"));
        module.setExecutionRoot(false);
        Model moduleRaw = new Model();
        Parent ownParent = new Parent();
        ownParent.setLocation("", locationIn(root.resolve("module/pom.xml"), 4));
        moduleRaw.setParent(ownParent);
        module.setOriginalModel(moduleRaw);
        module.setParent(project);

        ValidationContext context = ValidationContext.builder()
                .project(module)
                .configuration(new HygieneConfiguration())
                .localRepositoryDir(localRepository.toFile())
                .build();

        assertThat(PomLocations.of(context, dep, "version")).isEqualTo(FindingLocation.at("../pom.xml", 6));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void pathToAnotherDriveIsNotRelative() {
        assertThat(ValidatorFileUtils.relativePath(new File("D:\\work\\shop"), new File("C:\\Users\\me\\.m2\\par-1.0.pom")))
                .isEqualTo("C:/Users/me/.m2/par-1.0.pom");
    }
}
