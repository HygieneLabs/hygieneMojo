package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.TestGit;
import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.link;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

class CommitHistoryValidatorTest {

    private static final String CERTIFICATE =
            "-----BEGIN CERTIFICATE-----\nZmFrZQ==\n-----END CERTIFICATE-----\n";
    private static final String PRIVATE_KEY =
            "-----BEGIN PRIVATE KEY-----\nZmFrZQ==\n-----END PRIVATE KEY-----\n";
    private static final String SECRET = "db.password=hunter2hunter2\n";

    @TempDir
    Path root;

    private final HygieneConfiguration cfg = new HygieneConfiguration();

    @BeforeEach
    void branch() throws Exception {
        cfg.setScanCommitHistory(true);
        TestGit.init(root);
        write(root, "app.properties", "x=1\n");
        TestGit.commitAll(root);
        TestGit.git(root, "switch", "-q", "-c", "feature");
    }

    private List<Finding> run() {
        return new CommitHistoryValidator().validate(context(root, cfg));
    }

    private void commit(String file, String content) throws Exception {
        write(root, file, content);
        TestGit.commitAll(root);
    }

    @Test
    void doesNothingUnlessEnabled() throws Exception {
        commit("app.properties", SECRET);
        commit("app.properties", "x=1\n");
        cfg.setScanCommitHistory(false);

        assertThat(run()).isEmpty();
    }

    @Test
    void removedSecretIsError() throws Exception {
        commit("app.properties", "x=1\n" + SECRET);
        commit("app.properties", "x=1\n");

        assertThat(run()).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.ERROR);
            assertThat(f.ruleId()).isEqualTo("HM-SEC-004");
            assertThat(f.message()).contains("app.properties:2", "password").doesNotContain("hunter2");
            assertThat(f.location()).isEqualTo(FindingLocation.file("app.properties"));
        });
    }

    @Test
    void secretInAFileThatIsALinkNowIsError() throws Exception {
        commit("app.properties", SECRET);
        // the same text, but outside the repository
        Path outside = write(root, ".git/app.properties", SECRET);
        Files.delete(root.resolve("app.properties"));
        link(root.resolve("app.properties"), outside);
        TestGit.commitAll(root);

        assertThat(run()).singleElement().satisfies(f -> assertThat(f.ruleId()).isEqualTo("HM-SEC-004"));
    }

    @Test
    void secretInADeletedFileIsReportedWithoutALocation() throws Exception {
        commit("old/app.properties", SECRET);
        Files.delete(root.resolve("old/app.properties"));
        TestGit.commitAll(root);

        assertThat(run()).singleElement().satisfies(f -> assertThat(f.location()).isNull());
    }

    @Test
    void secretThatIsStillThereIsLeftToTheFileScan() throws Exception {
        commit("app.properties", SECRET);
        commit("app.properties", "x=1\n" + SECRET);

        assertThat(run()).isEmpty();
        assertThat(new HardcodedSecretValidator().validate(context(root))).hasSize(1);
    }

    @Test
    void envFileThatIsIgnoredNowIsReported() throws Exception {
        commit(".env", "DB_PASSWORD=hunter2hunter2\n");
        TestGit.git(root, "rm", "-q", "--cached", ".env");
        commit(".gitignore", ".env\n");

        assertThat(root.resolve(".env")).exists();
        assertThat(run()).hasSize(1);
    }

    @Test
    void whatIsNotScannedInFilesIsNotScannedInCommits() throws Exception {
        commit("src/test/resources/app.properties", SECRET);
        commit("node_modules/x/app.properties", SECRET);
        commit("app.properties", "db.password=${DB_PASSWORD}\n# db.password=hunter2hunter2\n");
        TestGit.git(root, "rm", "-q", "-r", "src", "node_modules");
        commit("app.properties", "x=1\n");

        assertThat(run()).isEmpty();
    }

    @Test
    void commitsOfTheBaselineBranchAreNotScanned() throws Exception {
        TestGit.git(root, "switch", "-q", "main");
        commit("app.properties", SECRET);
        commit("app.properties", "x=1\n");

        assertThat(run()).isEmpty();
    }

    @Test
    void unknownBranchIsInfo() {
        cfg.setBaselineBranch("nope");

        assertThat(run()).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.INFO);
            assertThat(f.message()).contains("could not compare with 'nope'");
        });
    }

    @Test
    void sensitiveFilesAddedAndRemovedAreReported() throws Exception {
        commit("server.pem", "x");
        commit("keys.properties", SECRET);
        commit("id_rsa", "x");
        commit("app.p12", "x");
        commit(".env", "x=1");
        TestGit.git(root, "rm", "-q", "server.pem", "keys.properties", "id_rsa", "app.p12", ".env");
        commit("app.properties", "x=1");

        List<Finding> findings = run();
        assertThat(findings).hasSize(5);
        assertThat(findings.toString())
                .contains("server.pem", "keys.properties", "id_rsa", "app.p12", ".env");
        assertThat(findings).allSatisfy(f -> {
            assertThat(f.severity()).isEqualTo(Severity.ERROR);
            assertThat(f.ruleId()).isEqualTo("HM-SEC-004");
        });
    }

    @Test
    void sensitiveFileThatIsStillThereIsLeftToSensitiveFileValidator() throws Exception {
        commit("server.pem", "x");

        assertThat(run()).isEmpty();
        assertThat(new SensitiveFileValidator().validate(context(root))).hasSize(1);
    }

    @Test
    void worksBelowTheRepositoryRoot() throws Exception {
        commit("service/app.properties", SECRET);
        commit("other/app.properties", SECRET);
        commit("service/app.properties", "x=1\n");
        commit("other/app.properties", "x=1\n");

        assertThat(new CommitHistoryValidator().validate(context(root.resolve("service"), cfg))).singleElement()
                .satisfies(f -> assertThat(f.location()).isEqualTo(FindingLocation.file("app.properties")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CERTIFICATE", "PUBLIC KEY", "RSA PUBLIC KEY"})
    void removedPublicPemBlockIsNotReported(String label) throws Exception {
        commit("ca.pem", CERTIFICATE.replace("CERTIFICATE", label));
        TestGit.git(root, "rm", "-q", "ca.pem");
        commit("app.properties", "x=1");
        assertThat(run()).isEmpty();
    }

    @Test
    void privateKeyReplacingCertificateAndThenDeletedIsReported() throws Exception {
        commit("server.pem", CERTIFICATE);
        commit("server.pem", PRIVATE_KEY);
        TestGit.git(root, "rm", "-q", "server.pem");
        commit("app.properties", "x=1");

        assertThat(run()).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.ERROR);
            assertThat(f.ruleId()).isEqualTo("HM-SEC-004");
            assertThat(f.message()).contains("server.pem");
            assertThat(f.location()).isNull();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"CERTIFICATE", "PUBLIC KEY", "RSA PUBLIC KEY"})
    void privateKeyReplacedByPublicPemBlockIsReported(String label) throws Exception {
        commit("server.pem", PRIVATE_KEY);
        commit("server.pem", CERTIFICATE.replace("CERTIFICATE", label));

        // The current file is public. The private key still appears in the history.
        assertThat(new SensitiveFileValidator().validate(context(root))).isEmpty();
        assertThat(run()).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.ERROR);
            assertThat(f.ruleId()).isEqualTo("HM-SEC-004");
            assertThat(f.message()).contains("server.pem");
        });
    }

    @Test
    void privateKeyBetweenCertificatesIsReported() throws Exception {
        commit("server.pem", CERTIFICATE);
        commit("server.pem", PRIVATE_KEY);
        commit("server.pem", CERTIFICATE);

        assertThat(new SensitiveFileValidator().validate(context(root))).isEmpty();
        assertThat(run()).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.ERROR);
            assertThat(f.ruleId()).isEqualTo("HM-SEC-004");
            assertThat(f.message()).contains("server.pem");
        });
    }
}
