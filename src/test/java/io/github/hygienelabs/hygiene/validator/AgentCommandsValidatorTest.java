package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.TestProjects;
import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.Severity;
import org.apache.maven.model.Model;
import org.apache.maven.model.Profile;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

class AgentCommandsValidatorTest {

    @TempDir
    Path root;

    private List<Finding> validate(MavenProject project) {
        return new AgentCommandsValidator().validate(TestProjects.context(project));
    }

    private void pom(String path, String content) throws IOException {
        write(root, path, "<project><groupId>com.example</groupId>" + content + "</project>");
    }

    private void agents(String path, String... commands) throws IOException {
        write(root, path, "```\n" + String.join("\n", commands) + "\n```\n");
    }

    @Test
    void reportsUnknownNames() throws IOException {
        pom("pom.xml", "<artifactId>demo</artifactId>");
        agents("AGENTS.md", "mvn -Pgone", "mvn -pl gone,:gone,other:demo", "mvn test -Dtest=GoneTest");

        assertThat(validate(TestProjects.project(root)))
                .extracting(Finding::severity)
                .containsExactly(Severity.INFO, Severity.WARNING, Severity.WARNING, Severity.WARNING, Severity.INFO);
    }

    @Test
    void knowsAllPomsAndClasses() throws IOException {
        pom("pom.xml", "<artifactId>demo</artifactId>");
        pom("web/pom.xml", "<artifactId>web-app</artifactId><profiles><profile><id>it</id></profile></profiles>");
        pom("web/ui/pom.xml", "<artifactId>ui</artifactId>");
        write(root, "web/src/test/java/a/FooTest.java", "class FooTest {}\nclass OtherTest {}");
        write(root, "broken/pom.xml", "<project");
        agents("web/AGENTS.md", "mvn -Pit,release-profile",
                "mvn -pl ui,web,./web/ui/,.,../..,:web-app,com.example:ui,broken,web\\ui,web/pom.xml",
                "mvn -Dtest=FooTest", "mvn -Dtest=a.FooTest#x", "mvn -Dtest=OtherTest");

        assertThat(validate(TestProjects.project(root))).isEmpty();
    }

    @Test
    void readsProfilesOfAParentOutsideTheRepository() throws IOException {
        pom("pom.xml", "<parent><groupId>org</groupId><artifactId>base</artifactId></parent><artifactId>demo</artifactId>");
        agents("CLAUDE.md", "mvn -Pcompany", "mvn -Pgone");
        Model model = new Model();
        model.setGroupId("org");
        model.setArtifactId("base");
        Profile profile = new Profile();
        profile.setId("company");
        model.addProfile(profile);
        MavenProject project = TestProjects.project(root);
        project.setParent(new MavenProject(model));

        assertThat(validate(project)).singleElement()
                .satisfies(f -> assertThat(f.message()).contains("'gone'", "CLAUDE.md:3"));
    }

    @Test
    void reportsNoProfileWhenAParentIsMissing() throws IOException {
        pom("pom.xml", "<parent><groupId>org</groupId><artifactId>base</artifactId></parent><artifactId>demo</artifactId>");
        agents("AGENTS.md", "mvn -Pgone");

        assertThat(validate(TestProjects.project(root))).isEmpty();
    }

    @Test
    void theAgentsFileOfThisRepositoryIsUpToDate() {
        assertThat(validate(TestProjects.project(Path.of("").toAbsolutePath()))).isEmpty();
    }
}
