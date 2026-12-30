package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

public final class SensitiveFileValidator implements HygieneValidator {

    private static final Set<String> DEFAULT_SENSITIVE_FILENAMES = Set.of(
            ".env",
            "application-local.properties", "application-local.yml", "application-local.yaml",
            "secrets.yml", "secrets.yaml", "secrets.json",
            "credentials.json", "serviceaccount.json", "service-account.json",
            "id_rsa", "id_dsa", "id_ecdsa", "id_ed25519", "id_ed25519_sk", "id_ecdsa_sk",
            ".netrc", "_netrc", ".pypirc", ".git-credentials", ".pgpass", ".htpasswd", "kubeconfig", "secring.gpg", ".dockercfg",
            ".dockerconfigjson", "settings-security.xml"
    );

    private static final Set<String> DEFAULT_SENSITIVE_EXTENSIONS = Set.of(
            ".pem", ".key", ".p12", ".pfx", ".jks", ".jceks", ".bks", ".bcfks", ".keystore", ".cer", ".der",
            // Apple and PuTTY private keys, and the KeePass password database
            ".p8", ".ppk", ".kdbx",
            // terraform keeps every resource attribute in there, passwords included,
            // and the file is not always called terraform.tfstate
            ".tfstate", ".tfstate.backup"
    );

    /**
     * A certificate is public, only the private key is a secret. A file with one of these extensions is therefore
     * reported only when it holds something else as well, or when it cannot be read as text.
     */
    private static final Set<String> CERTIFICATE_EXTENSIONS = Set.of(".pem", ".cer", ".der");

    /** A public certificate: base64 text between the markers, and nothing else. */
    private static final Pattern PUBLIC_CERTIFICATE = Pattern.compile(
            "-----BEGIN CERTIFICATE-----[A-Za-z0-9+/\\s]+={0,2}\\s*-----END CERTIFICATE-----");

    // these are committed on purpose: templates, shared defaults, and .env.vault is encrypted
    private static final Set<String> COMMITTED_ENV_EXTENSIONS = Set.of(
            ".example", ".sample", ".template", ".dist", ".defaults", ".schema", ".vault");

    @Override
    public ValidationScope scope() {
        return ValidationScope.ROOT_ONLY;
    }

    @Override
    public List<Finding> validate(ValidationContext context) {
        HygieneConfiguration cfg = context.getConfiguration();

        Set<String> sensitiveFilenames = HygieneConfiguration.merge(
                DEFAULT_SENSITIVE_FILENAMES, lower(cfg.getAdditionalSensitiveFilenames()));
        List<String> userExtensions = lower(cfg.getAdditionalSensitiveExtensions());
        Set<String> sensitiveExtensions = HygieneConfiguration.merge(
                DEFAULT_SENSITIVE_EXTENSIONS, userExtensions);

        File root = context.getProjectRoot();
        List<String> candidates = new ArrayList<>();
        scanDirectory(root, root, sensitiveFilenames, sensitiveExtensions, userExtensions, candidates, context);
        if (candidates.isEmpty()) return List.of();

        Optional<GitFiles> git = GitFiles.of(root);
        GitignorePatterns gitignore = GitignorePatterns.parse(ValidatorFileUtils.readGitignoreLines(root));

        List<Finding> findings = new ArrayList<>();
        if (git.isEmpty()) {
            // git was asked and could not answer: .gitignore alone does not tell what is committed
            String problem = GitFiles.problem(root);
            if (problem != null) findings.add(Finding.of(Severity.WARNING, getClass().getSimpleName(),
                    problem, "HM-SEC-003"));
        }
        for (String path : candidates) {
            String name = ValidatorFileUtils.fileName(path);
            if (git.isPresent() && git.get().tracked().contains(path)) {
                // .gitignore has no effect on a file that is already tracked
                findings.add(finding(path, "Sensitive file is committed to git: " + path
                        + " — run 'git rm --cached " + path + "', add it to .gitignore"
                        + " and replace any credentials it contains."));
            } else if (git.isPresent() ? git.get().untracked().contains(path)
                    : !gitignore.isIgnored(path)) {
                findings.add(finding(path, "Sensitive file present and not excluded by .gitignore: " + path
                        + " — add '" + (isSensitivePath(path) ? path : name) + "' to .gitignore."));
            }
        }
        return List.copyOf(findings);
    }

    private Finding finding(String path, String message) {
        return Finding.of(Severity.ERROR, getClass().getSimpleName(), message,
                "HM-SEC-003", FindingLocation.file(path));
    }

    private void scanDirectory(File projectRoot, File directory,
                               Set<String> filenames, Set<String> extensions, List<String> userExtensions,
                               List<String> candidates, ValidationContext context) {
        File[] entries = ValidatorFileUtils.listWithoutLinks(directory);
        if (entries == null) return;

        for (File entry : entries) {
            if (entry.isDirectory()) {
                if (ValidatorFileUtils.shouldSkipDirectory(entry, context)) continue;
                // tls tests need certificates and keys, they protect nothing
                if (ValidatorFileUtils.isTestSourceDirectory(projectRoot, entry)) continue;
                scanDirectory(projectRoot, entry, filenames, extensions, userExtensions, candidates, context);
            } else if (isReportable(entry, ValidatorFileUtils.relativePath(projectRoot, entry), filenames, extensions, userExtensions)) {
                candidates.add(ValidatorFileUtils.relativePath(projectRoot, entry));
            }
        }
    }

    /**
     * @return true when the file has to be reported. A name the user listed in
     * {@code additionalSensitiveFilenames} is always reported, whatever the file holds. Any other file with a
     * certificate extension is skipped when it holds only public certificates.
     */
    private static boolean isReportable(File entry, String relativePath,
                                        Set<String> filenames, Set<String> extensions,
                                        List<String> userExtensions) {
        if (!isSensitive(entry.getName(), filenames, extensions) && !isSensitivePath(relativePath)) {
            return false;
        }
        if (filenames.contains(entry.getName().toLowerCase(Locale.ROOT))) {
            return true;
        }
        return !isPublicCertificateOnly(entry, userExtensions);
    }

    /**
     * Whether a path is sensitive by name alone, without reading the file. Used for files that
     * only exist in commit history, where there is no content left to inspect.
     */
    static boolean isSensitiveFile(String path, HygieneConfiguration cfg) {
        Set<String> sensitiveFilenames = HygieneConfiguration.merge(
                DEFAULT_SENSITIVE_FILENAMES, lower(cfg.getAdditionalSensitiveFilenames()));
        Set<String> sensitiveExtensions = HygieneConfiguration.merge(
                DEFAULT_SENSITIVE_EXTENSIONS, lower(cfg.getAdditionalSensitiveExtensions()));
        return isSensitivePath(path)
                || isSensitive(ValidatorFileUtils.fileName(path), sensitiveFilenames, sensitiveExtensions);
    }

    private static boolean isSensitivePath(String path) {
        String normalized = path.replace('\\', '/').toLowerCase(Locale.ROOT);
        return normalized.equals(".docker/config.json")
                || normalized.endsWith("/.docker/config.json")
                || normalized.equals(".kube/config")
                || normalized.endsWith("/.kube/config")
                || normalized.equals(".aws/credentials")
                || normalized.endsWith("/.aws/credentials");
    }

    private static boolean isSensitive(String fileName,
                                       Set<String> filenames, Set<String> extensions) {
        String name = fileName.toLowerCase(Locale.ROOT);
        return filenames.contains(name) || ValidatorFileUtils.hasExtension(name, extensions)
                || isEnvFile(name);
    }

    private static boolean isEnvFile(String name) {
        return name.startsWith(".env.") && !ValidatorFileUtils.hasExtension(name, COMMITTED_ENV_EXTENSIONS);
    }

    /**
     * @return true when the file is a built-in certificate extension that holds one or more public certificates and
     * nothing else, so there is nothing secret in it. An extension the user added to
     * {@code additionalSensitiveExtensions} is always reported by name, and so is a file that cannot be read as text,
     * that also holds a private key, or that holds anything besides base64 between the certificate markers.
     */
    private static boolean isPublicCertificateOnly(String name, String text,
                                                   List<String> userExtensions) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (CERTIFICATE_EXTENSIONS.stream().noneMatch(lower::endsWith)) {
            return false;
        }
        if (userExtensions.stream().anyMatch(lower::endsWith)) {
            return false;
        }
        if (text == null || text.indexOf('\0') >= 0 || text.contains("PRIVATE KEY")) {
            return false;
        }
        String withoutCertificates = withoutCertificates(text);
        return !withoutCertificates.equals(text) && withoutCertificates.isBlank();
    }

    private static boolean isPublicCertificateOnly(File file, List<String> userExtensions) {
        return isPublicCertificateOnly(file.getName(), readText(file), userExtensions);
    }

    static boolean isPublicCertificateOnly(String path, String text, HygieneConfiguration cfg) {
        String name = ValidatorFileUtils.fileName(path).toLowerCase(Locale.ROOT);
        if (lower(cfg.getAdditionalSensitiveFilenames()).contains(name)) return false;
        return isPublicCertificateOnly(name, text, cfg.getAdditionalSensitiveExtensions());
    }

    private static String readText(File file) {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            String text = decoder.decode(ByteBuffer.wrap(Files.readAllBytes(file.toPath()))).toString();
            return text.indexOf('\0') >= 0 ? null : text;
        } catch (CharacterCodingException e) {
            return null;
        } catch (IOException e) {
            return null;
        }
    }

    private static String withoutCertificates(String text) {
        return PUBLIC_CERTIFICATE.matcher(text).replaceAll("");
    }

    private static List<String> lower(List<String> names) {
        return names.stream().map(n -> n.toLowerCase(Locale.ROOT)).toList();
    }
}
