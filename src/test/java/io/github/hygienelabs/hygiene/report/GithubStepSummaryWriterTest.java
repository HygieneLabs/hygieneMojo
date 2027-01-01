package io.github.hygienelabs.hygiene.report;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GithubStepSummaryWriterTest {

    @TempDir
    Path tempDir;

    @Test
    void appendsEscapedTable() throws Exception {
        Path summary = tempDir.resolve("summary.md");
        Files.writeString(summary, "existing\n");
        Finding finding =
                new Finding(
                        Severity.ERROR,
                        "Validator", "bad | <tag>\nnext", "HM-1",
                        new FindingLocation("src/A.java", 3, 3));
        GithubStepSummaryWriter.append(summary, List.of(finding));
        String text = Files.readString(summary);
        assertThat(text).startsWith("existing");
        assertThat(text).contains("1 error(s), 0 warning(s).");
        assertThat(text).contains("| ERROR | HM-1 | src/A.java:3 | bad \\| &lt;tag&gt; next |");
        assertThat(text.split("HM-1", -1)).hasSize(2);
    }

    @Test
    void builtInRuleLinksToItsPageAndCustomRuleStaysPlain() throws Exception {
        Path summary = tempDir.resolve("summary.md");
        Files.writeString(summary, "existing\n");
        Finding builtIn =
                new Finding(
                        Severity.WARNING,
                        "Validator", "message", "HM-SRC-007",
                        new FindingLocation("src/A.java", 3, 3));
        Finding custom =
                new Finding(
                        Severity.WARNING,
                        "Validator", "message", "MY|RULE",
                        new FindingLocation("src/A.java", 3, 3));
        GithubStepSummaryWriter.append(summary, List.of(builtIn, custom));
        String text = Files.readString(summary);
        assertThat(text)
                .contains(
                        "| WARNING | [HM-SRC-007](https://github.com/HygieneLabs/hygieneMojo"
                                + "/blob/main/docs/rules/HM-SRC-007.md) | src/A.java:3 | message |");
        assertThat(text).contains("| WARNING | MY\\|RULE | src/A.java:3 | message |");
    }

    @Test
    void sameFindingInTwoModulesIsAppendedForBoth() throws Exception {
        Path summary = tempDir.resolve("summary.md");
        Files.writeString(summary, "existing\n");
        MavenProject root = new MavenProject();
        root.setFile(tempDir.resolve("pom.xml").toFile());
        Finding finding =
                new Finding(
                        Severity.ERROR,
                        "Validator",
                        "message",
                        "HM-1",
                        new FindingLocation("pom.xml", 3, 3));
        for (String module : List.of("a", "b")) {
            List<Finding> all =
                    ReactorFindings.add(
                            root,
                            module.equals("a") ? 1 : 2,
                            List.of(finding),
                            tempDir.resolve(module).toFile(),
                            tempDir.toFile());
            ReactorFindings.SummaryPart part =
                    ReactorFindings.markSummaryWritten(
                            root, all, GithubStepSummaryWriter.MAX_FINDINGS);
            GithubStepSummaryWriter.append(summary, part.listed(), part.newFindings(), all.size());
        }
        String text = Files.readString(summary);
        assertThat(text).contains("a/pom.xml:3").contains("b/pom.xml:3");
        assertThat(text.split("HM-1", -1)).hasSize(3);
        List<Finding> again =
                ReactorFindings.add(
                        root, 1, List.of(finding), tempDir.resolve("a").toFile(), tempDir.toFile());
        assertThat(
                ReactorFindings.markSummaryWritten(
                        root, again, GithubStepSummaryWriter.MAX_FINDINGS).listed())
                .isEmpty();
    }

    @Test
    void countsAllFindingsWhenOnlyFirstHundredAreListed() throws Exception {
        Path summary = tempDir.resolve("summary.md");
        Files.createFile(summary);
        java.util.List<Finding> all = new java.util.ArrayList<>();
        for (int i = 0; i < 151; i++) {
            all.add(
                    new Finding(
                            Severity.ERROR,
                            "Validator",
                            "message " + i,
                            "HM-1",
                            new FindingLocation("src/A.java", 3, 3)));
        }
        GithubStepSummaryWriter.append(summary, all.subList(0, 100), all, all.size());
        String text = Files.readString(summary);
        assertThat(text).contains("151 error(s), 0 warning(s)");
        assertThat(text).contains("And 51 more finding(s), see the build log.");
    }

    @Test
    void countsOnlyNewFindingsOfEachModule() throws Exception {
        Path summary = tempDir.resolve("summary.md");
        Files.createFile(summary);
        List<Finding> firstModule = List.of(
                finding(Severity.ERROR, "e1"), finding(Severity.ERROR, "e2"), finding(Severity.ERROR, "e3"),
                finding(Severity.WARNING, "w1"), finding(Severity.WARNING, "w2"),
                finding(Severity.WARNING, "w3"));
        List<Finding> secondModule = new java.util.ArrayList<>(firstModule);
        secondModule.add(finding(Severity.ERROR, "e4"));
        MavenProject project = new MavenProject();
        ReactorFindings.SummaryPart first = ReactorFindings.markSummaryWritten(project, firstModule, 100);
        GithubStepSummaryWriter.append(summary, first.listed(), first.newFindings(), firstModule.size());
        ReactorFindings.SummaryPart second = ReactorFindings.markSummaryWritten(project, secondModule, 100);
        GithubStepSummaryWriter.append(summary, second.listed(), second.newFindings(), secondModule.size());
        String text = Files.readString(summary);
        String[] parts = text.split("## HygieneMojo findings");
        assertThat(parts).hasSize(3);
        assertThat(parts[1]).contains("3 error(s), 3 warning(s)");
        assertThat(parts[2]).contains("1 error(s), 0 warning(s)");
        assertThat(text).doesNotContain("4 error(s)");
    }

    private static Finding finding(Severity severity, String message) {
        return new Finding(severity, "Validator", message, "HM-1", new FindingLocation("src/A.java", 3, 3));
    }
}
