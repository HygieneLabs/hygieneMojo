package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

class MavenCommandValidatorTest {

    @TempDir
    Path root;

    private List<Finding> run() {
        return new MavenCommandValidator().validate(context(root));
    }

    private void pom(String file, String artifactId, String extra) throws Exception {
        write(root, file, """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>com.acme</groupId>
                  <artifactId>%s</artifactId>
                  <version>1</version>
                  %s
                </project>
                """.formatted(artifactId, extra));
    }

    @Test
    void unknownModuleIsWarning() throws Exception {
        pom("pom.xml", "app", "");
        write(root, "AGENTS.md", "Run `mvn test -pl legacy` first.\n");

        assertThat(run()).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.WARNING);
            assertThat(f.ruleId()).isEqualTo("HM-AI-006");
            assertThat(f.message()).contains("'legacy'");
            assertThat(f.location()).isEqualTo(FindingLocation.at("AGENTS.md", 1));
        });
    }

    @Test
    void unknownProfileIsInfo() throws Exception {
        pom("pom.xml", "app", "");
        write(root, "AGENTS.md", "Run `mvn test -Pnope` first.\n");

        assertThat(run()).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.INFO);
            assertThat(f.message()).contains("'nope'");
        });
    }

    @Test
    void existingModuleAndProfilePass() throws Exception {
        pom("pom.xml", "app", "<profiles><profile><id>fast</id></profile></profiles>");
        pom("core/pom.xml", "core", "");
        write(root, "AGENTS.md", "Run `mvn test -Pfast -pl core,:core,com.acme:core` first.\n");

        assertThat(run()).isEmpty();
    }

    @Test
    void modulePathCanBeRelativeToTheAgentFile() throws Exception {
        pom("pom.xml", "app", "");
        pom("docs/core/pom.xml", "core", "");
        write(root, "docs/AGENTS.md", "Run `mvn test -pl core` first.\n");

        assertThat(run()).isEmpty();
    }

    @Test
    void profileIsNotReportedWhenAParentIsMissing() throws Exception {
        pom("pom.xml", "app",
                "<parent><groupId>org.other</groupId><artifactId>parent</artifactId><version>1</version></parent>");
        write(root, "AGENTS.md", "Run `mvn test -Pnope` first.\n");

        assertThat(run()).isEmpty();
    }
}