package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.TestGit;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

class SensitiveFileValidatorTest {

    @TempDir
    Path root;

    private final SensitiveFileValidator validator = new SensitiveFileValidator();

    @Test
    void noSensitiveFilesPasses() throws Exception {
        write(root, "README.md", "# demo");

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @Test
    void filesOfASubmoduleOrACloneInsideTheProjectAreLeftToThatRepository() throws Exception {
        write(root, "vendor/lib/.git", "gitdir: ../../.git/modules/lib\n");
        write(root, "vendor/lib/.env", "A=1");
        write(root, "tools/clone/.git/HEAD", "ref: refs/heads/main\n");
        write(root, "tools/clone/.env", "A=1");
        assertThat(validator.validate(context(root))).isEmpty();

        write(root, "tools/.env", "A=1");
        assertThat(validator.validate(context(root))).singleElement()
                .satisfies(f -> assertThat(f.location()).isEqualTo(FindingLocation.file("tools/.env")));
    }

    @Test
    void unignoredEnvFileIsError() throws Exception {
        write(root, ".env", "A=1");

        assertThat(validator.validate(context(root))).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.ERROR);
            assertThat(f.ruleId()).isEqualTo("HM-SEC-003");
            assertThat(f.location()).isEqualTo(FindingLocation.file(".env"));
        });
    }

    @Test
    void ignoredEnvFilePasses() throws Exception {
        write(root, ".env", "A=1");
        write(root, ".gitignore", ".env\n");

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @Test
    void pemFileIsErrorUnlessWildcardIgnored() throws Exception {
        write(root, "certs/server.pem", "x");
        assertThat(validator.validate(context(root))).singleElement()
                .satisfies(f -> assertThat(f.location().filePath()).isEqualTo("certs/server.pem"));

        write(root, ".gitignore", "*.pem\n");
        assertThat(validator.validate(context(root))).isEmpty();
    }

    private static final String CERTIFICATE = """
            -----BEGIN CERTIFICATE-----
            MIIBszCCAVmgAwIBAgIUQ2VydGlmaWNhdGUwCgYIKoZIzj0EAwIwEjEQMA4GA1UE
            -----END CERTIFICATE-----
            """;

    @Test
    void pemFileWithOnlyCertificatesIsNotReported() throws Exception {
        write(root, "certs/ca.pem", CERTIFICATE);

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @Test
    void cerFileWithOnlyCertificatesIsNotReported() throws Exception {
        write(root, "certs/root.cer", CERTIFICATE);

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @Test
    void pemFileWithACertificateAndAPrivateKeyIsReported() throws Exception {
        write(root, "certs/server.pem", CERTIFICATE + """
                -----BEGIN PRIVATE KEY-----
                MIIBszCCAVmgAwIBAgIUQ2VydGlmaWNhdGUwCgYIKoZIzj0EAwIwEjEQMA4GA1UE
                -----END PRIVATE KEY-----
                """);

        assertThat(validator.validate(context(root))).singleElement()
                .satisfies(f -> assertThat(f.location().filePath()).isEqualTo("certs/server.pem"));
    }

    @Test
    void certificateFileWithSomethingElseInItIsReported() throws Exception {
        write(root, "certs/ca.pem", CERTIFICATE + "password=secret\n");

        assertThat(validator.validate(context(root))).singleElement()
                .satisfies(f -> assertThat(f.location().filePath()).isEqualTo("certs/ca.pem"));
    }

    @Test
    void certificateFileThatCannotBeReadAsTextIsReported() throws Exception {
        Files.createDirectories(root.resolve("certs"));
        Files.write(root.resolve("certs/root.der"), new byte[] {(byte) 0x30, (byte) 0x82, 0x00, (byte) 0xFF});

        assertThat(validator.validate(context(root))).singleElement()
                .satisfies(f -> assertThat(f.location().filePath()).isEqualTo("certs/root.der"));
    }

    @Test
    void extensionTheUserAddedIsReportedByName() throws Exception {
        write(root, "certs/root.cer", CERTIFICATE);
        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setAdditionalSensitiveExtensions(List.of(".cer"));

        assertThat(validator.validate(context(root, cfg))).singleElement()
                .satisfies(f -> assertThat(f.location().filePath()).isEqualTo("certs/root.cer"));
    }

    @Test
    void customSensitiveFilenameIsChecked() throws Exception {
        write(root, "db-credentials.conf", "x");
        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setAdditionalSensitiveFilenames(List.of("db-credentials.conf"));

        assertThat(validator.validate(context(root))).isEmpty();
        assertThat(validator.validate(context(root, cfg))).hasSize(1);
    }

    @Test
    void committedFileIsErrorEvenWhenIgnored() throws Exception {
        TestGit.init(root);
        write(root, ".env", "A=1");
        TestGit.commitAll(root);
        write(root, ".gitignore", ".env\n");

        assertThat(validator.validate(context(root))).singleElement().satisfies(f -> {
            assertThat(f.message()).contains("committed to git", "git rm --cached .env");
            assertThat(f.location()).isEqualTo(FindingLocation.file(".env"));
        });
    }

    @Test
    void gitDecidesWhatIsIgnored() throws Exception {
        TestGit.init(root);
        write(root, "secrets/server.key", "x");
        write(root, "module/config/.env", "A=1");
        write(root, "module/.gitignore", "config/\n");
        assertThat(validator.validate(context(root))).singleElement()
                .satisfies(f -> assertThat(f.location().filePath()).isEqualTo("secrets/server.key"));

        write(root, ".gitignore", "secrets/\n");
        assertThat(validator.validate(context(root))).isEmpty();
    }

    @Test
    void projectBelowTheRepositoryRootIsChecked() throws Exception {
        TestGit.init(root);
        write(root, "service/.env", "A=1");
        TestGit.commitAll(root);

        assertThat(validator.validate(context(root.resolve("service")))).singleElement()
                .satisfies(f -> assertThat(f.location()).isEqualTo(FindingLocation.file(".env")));
    }

    @Test
    void projectInAnIgnoredDirectoryOfAnotherRepositoryIsChecked() throws Exception {
        TestGit.init(root);
        write(root, ".gitignore", "target/\n");
        write(root, "target/unpacked/.env", "A=1");

        assertThat(validator.validate(context(root.resolve("target/unpacked")))).hasSize(1);
    }

    @Test
    void testCertificatesAreSkipped() throws Exception {
        write(root, "src/test/resources/certs/server.key", "x");
        write(root, "module/src/test/resources/keystore.jks", "x");

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROD.PEM", ".ENV", ".env.local", ".env.production", ".env.prod", ".env.test",
            "ssh/id_rsa", "id_ed25519", ".netrc", ".pypirc", ".git-credentials", "AuthKey.p8", "my.ppk", "vault.kdbx",
            "infra/terraform.tfstate", "infra/prod.tfstate", "infra/prod.tfstate.backup",
            "kubeconfig", ".htpasswd"})
    void namesAreRecognizedInAnyCase(String path) throws Exception {
        write(root, path, "x");

        assertThat(validator.validate(context(root))).singleElement()
                .satisfies(f -> assertThat(f.location().filePath()).isEqualTo(path));
    }

    @Test
    void lookAlikesPass() throws Exception {
        write(root, "id_rsa.pub", "x");
        write(root, ".npmrc", "registry=https://repo.example.com");
        write(root, ".env.example", "A=");
        write(root, ".env.sample", "A=");
        write(root, ".env.template", "A=");
        write(root, ".env.dist", "A=");
        write(root, ".env.defaults", "A=1");
        write(root, ".env.schema", "A=");
        write(root, ".env.vault", "A=");
        write(root, ".envrc", "export A=1");
        write(root, "notes.tfstate.txt", "x");

        assertThat(validator.validate(context(root))).isEmpty();
    }

    @Test
    void negatedPatternIsNotIgnoredWithoutGit() throws Exception {
        write(root, ".env", "A=1");
        write(root, ".gitignore", ".env*\n!.env\n");

        assertThat(validator.validate(context(root))).hasSize(1);
    }
}
