package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import org.apache.maven.model.Dependency;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static io.github.hygienelabs.hygiene.TestProjects.dependency;
import static io.github.hygienelabs.hygiene.TestProjects.locationIn;
import static io.github.hygienelabs.hygiene.TestProjects.project;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

class LicenseComplianceValidatorTest {

    @TempDir
    Path root;

    @TempDir
    Path repo;

    private final HygieneConfiguration cfg = new HygieneConfiguration();
    private MavenProject project;

    @BeforeEach
    void setUp() {
        cfg.setValidateLicenses(true);
        project = project(root);
    }

    private List<Finding> run(Dependency... deps) {
        return run(List.of(), deps);
    }

    private List<Finding> run(List<MavenProject> reactor, Dependency... deps) {
        for (Dependency d : deps) project.getModel().addDependency(d);
        return new LicenseComplianceValidator().validate(ValidationContext.builder()
                .project(project)
                .configuration(cfg)
                .localRepositoryDir(repo.toFile())
                .reactorProjects(reactor)
                .build());
    }

    private void pom(String artifactId, String body) throws IOException {
        write(repo, "org/lib/" + artifactId + "/1.0/" + artifactId + "-1.0.pom",
                "<project><modelVersion>4.0.0</modelVersion><groupId>org.lib</groupId><artifactId>" + artifactId
                        + "</artifactId><version>1.0</version>" + body + "</project>");
    }

    private static String licenses(String... names) {
        StringBuilder sb = new StringBuilder("<licenses>");
        for (String n : names) sb.append("<license><name>").append(n).append("</name></license>");
        return sb.append("</licenses>").toString();
    }

    private static Dependency lib(String artifactId) {
        return dependency("org.lib", artifactId, "1.0");
    }

    @Test
    void doesNothingUnlessEnabled() {
        cfg.setValidateLicenses(false);
        assertThat(run(lib("a"))).isEmpty();
    }

    @Test
    void recognizedLicensePasses() throws IOException {
        pom("a", licenses("Apache License, Version 2.0"));
        assertThat(run(lib("a"))).isEmpty();
    }

    @Test
    void missingLicenseIsWarningAtTheDependency() throws IOException {
        pom("a", "");
        Dependency dep = lib("a");
        dep.setLocation("", locationIn(root.resolve("pom.xml"), 12));

        assertThat(run(dep)).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.WARNING);
            assertThat(f.ruleId()).isEqualTo("HM-LIC-001");
            assertThat(f.location().startLine()).isEqualTo(12);
        });
    }

    @Test
    void licenseIsInheritedFromTheParentPom() throws IOException {
        pom("a", "<parent><groupId>org.lib</groupId><artifactId>parent</artifactId><version>1.0</version></parent>");
        pom("parent", licenses("GPL-3.0"));
        cfg.setDeniedLicenses(List.of("GPL-3.0-only"));

        assertThat(run(lib("a"))).singleElement()
                .satisfies(f -> assertThat(f.ruleId()).isEqualTo("HM-LIC-002"));
    }

    @Test
    void unresolvedPomIsReportedAsUndeterminedNotAsMissing() throws IOException {
        pom("child", "<parent><groupId>org.lib</groupId><artifactId>gone</artifactId><version>1.0</version></parent>");

        assertThat(run(lib("absent"), lib("child"))).hasSize(2).allSatisfy(f -> {
            assertThat(f.ruleId()).isEqualTo("HM-LIC-003");
            assertThat(f.message()).contains("could not be determined");
        });
    }

    @Test
    void deniedLicenseIsErrorHoweverItIsSpelled() throws IOException {
        pom("a", licenses("GNU General Public License, version 3"));
        cfg.setDeniedLicenses(List.of("gpl-3.0-ONLY"));

        assertThat(run(lib("a"))).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.ERROR);
            assertThat(f.message()).contains("org.lib:a:1.0", "GPL-3.0-only");
        });
    }

    @Test
    void dualLicensedDependencyIsFineWhenOneChoiceIsNotDenied() throws IOException {
        pom("a", licenses("EPL 2.0", "GPL2 w/ CPE"));
        cfg.setDeniedLicenses(List.of("GPL-2.0-with-classpath-exception"));
        assertThat(run(lib("a"))).isEmpty();
    }

    @Test
    void orExpressionIsFineWhenOneChoiceIsAllowed() throws IOException {
        pom("a", licenses("Apache-2.0 OR MIT"));
        cfg.setAllowedLicenses(List.of("Apache-2.0"));

        assertThat(run(lib("a"))).isEmpty();
    }

    @Test
    void orExpressionIsFineWhenOneChoiceIsNotDenied() throws IOException {
        pom("a", licenses("GPL-3.0-only OR MIT"));
        cfg.setDeniedLicenses(List.of("GPL-3.0-only"));

        assertThat(run(lib("a"))).isEmpty();
    }

    @Test
    void orExpressionIsDeniedWhenEveryChoiceIsDenied() throws IOException {
        pom("a", licenses("GPL-3.0-only OR AGPL-3.0-only"));
        cfg.setDeniedLicenses(List.of("GPL-3.0-only", "AGPL-3.0-only"));

        assertThat(run(lib("a"))).singleElement().satisfies(f -> {
            assertThat(f.ruleId()).isEqualTo("HM-LIC-002");
            assertThat(f.message()).contains("GPL-3.0-only", "AGPL-3.0-only");
            assertThat(f.message()).endsWith("is licensed under GPL-3.0-only or AGPL-3.0-only.");
        });
    }

    @Test
    void urlOfOneChoiceDoesNotDecideForTheOthers() throws IOException {
        pom("a", "<licenses><license><name>GPL-3.0-only OR MIT</name>"
                + "<url>https://www.gnu.org/licenses/gpl-3.0.html</url></license></licenses>");
        cfg.setDeniedLicenses(List.of("GPL-3.0-only"));

        assertThat(run(lib("a"))).isEmpty();
    }

    @Test
    void choicesWithFullNamesAreNormalizedBeforeMatching() throws IOException {
        pom("a", licenses("Apache License 2.0 OR MIT License"));
        cfg.setAllowedLicenses(List.of("Apache License 2.0", "MIT License"));

        assertThat(run(lib("a"))).isEmpty();
    }

    @Test
    void choicesOfDeniedLicensesAreRecognized() throws IOException {
        pom("a", licenses("GPL-3.0 OR AGPL-3.0"));
        cfg.setDeniedLicenses(List.of("GPL-3.0", "AGPL-3.0"));

        assertThat(run(lib("a"))).singleElement().satisfies(f -> assertThat(f.ruleId()).isEqualTo("HM-LIC-002"));
    }

    @Test
    void wholeExpressionInTheAllowedListKeepsWorking() throws IOException {
        pom("a", licenses("Apache-2.0 OR MIT"));
        cfg.setAllowedLicenses(List.of("Apache-2.0 OR MIT"));

        assertThat(run(lib("a"))).isEmpty();
    }

    @Test
    void licenseWithOnlyAUrlIsHandled() throws IOException {
        pom("a", "<licenses><license><url>https://www.apache.org/licenses/LICENSE-2.0.txt</url></license></licenses>");
        cfg.setAllowedLicenses(List.of("Apache-2.0"));

        assertThat(run(lib("a"))).isEmpty();
    }

    @Test
    void emptyOrMissingEntriesInTheListsAreSkipped() throws IOException {
        pom("a", licenses("MIT"));
        cfg.setAllowedLicenses(java.util.Arrays.asList("", null, "MIT"));

        assertThat(run(lib("a"))).isEmpty();
    }

    @Test
    void wholeChoiceInTheAllowedListMeansOnlyThatChoice() throws IOException {
        pom("a", licenses("GPL-2.0-only"));
        cfg.setAllowedLicenses(List.of("CDDL-1.0 OR GPL-2.0-only"));

        assertThat(run(lib("a"))).singleElement()
                .satisfies(f -> assertThat(f.ruleId()).isEqualTo("HM-LIC-003"));
    }

    @Test
    void wholeChoiceInTheDeniedListDoesNotDenyItsParts() throws IOException {
        pom("a", licenses("MIT"));
        cfg.setDeniedLicenses(List.of("GPL-3.0-only OR MIT"));

        assertThat(run(lib("a"))).isEmpty();
    }

    @Test
    void andExpressionIsNotSplitIntoChoices() throws IOException {
        pom("a", licenses("Apache-2.0 AND MIT"));
        cfg.setAllowedLicenses(List.of("Apache-2.0"));

        assertThat(run(lib("a"))).singleElement().satisfies(f -> {
            assertThat(f.ruleId()).isEqualTo("HM-LIC-003");
            assertThat(f.message()).contains("Apache-2.0 AND MIT");
        });
    }

    @Test
    void laterVersionNameIsNotSplitAtTheWordOr() throws IOException {
        pom("a", licenses("GPL-3.0-or-later"));
        cfg.setAllowedLicenses(List.of("GPL-3.0-or-later"));

        assertThat(run(lib("a"))).isEmpty();
    }

    @Test
    void deniedChoiceIsNotRescuedByTheAllowedList() throws IOException {
        pom("a", licenses("MIT", "GPL-3.0"));
        cfg.setDeniedLicenses(List.of("MIT"));
        cfg.setAllowedLicenses(List.of("MIT"));

        assertThat(run(lib("a"))).singleElement().satisfies(f -> {
            assertThat(f.ruleId()).isEqualTo("HM-LIC-003");
            assertThat(f.message()).contains("GPL-3.0-only").doesNotContain("MIT");
        });
    }

    @Test
    void licenseOutsideTheAllowedListIsWarning() throws IOException {
        pom("a", licenses("MIT"));
        pom("b", licenses("MPL 2.0"));
        cfg.setAllowedLicenses(List.of("The MIT License", "Apache-2.0"));

        assertThat(run(lib("a"), lib("b"))).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.WARNING);
            assertThat(f.ruleId()).isEqualTo("HM-LIC-003");
            assertThat(f.message()).contains("org.lib:b", "MPL-2.0");
        });
    }

    @Test
    void unrecognizedLicenseIsWarningUntilItIsAllowedByName() throws IOException {
        pom("a", licenses("Acme License"));
        assertThat(run(lib("a"))).singleElement()
                .satisfies(f -> assertThat(f.message()).contains("Unrecognized license", "Acme License"));

        cfg.setAllowedLicenses(List.of("acme license"));
        assertThat(run()).isEmpty();
    }

    @Test
    void testScopeAndReactorModulesAreSkipped() {
        MavenProject sibling = new MavenProject();
        sibling.setGroupId("org.lib");
        sibling.setArtifactId("sibling");
        sibling.setVersion("1.0");

        assertThat(run(List.of(sibling), dependency("org.lib", "t", "1.0", "test"), lib("sibling"))).isEmpty();
    }
}
