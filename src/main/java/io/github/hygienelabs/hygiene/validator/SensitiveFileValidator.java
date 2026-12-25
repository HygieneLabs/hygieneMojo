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

public final class SensitiveFileValidator implements HygieneValidator {

    private static final Set<String> DEFAULT_SENSITIVE_FILENAMES = Set.of(
            ".env",
            "application-local.properties", "application-local.yml", "application-local.yaml",
            "secrets.yml", "secrets.yaml", "secrets.json",
            "credentials.json", "serviceaccount.json", "service-account.json",
            "id_rsa", "id_dsa", "id_ecdsa", "id_ed25519",
            ".netrc", "_netrc", ".pypirc", ".git-credentials", ".pgpass", ".htpasswd", "kubeconfig"
    );

    private static final Set<String> DEFAULT_SENSITIVE_EXTENSIONS = Set.of(
            ".pem", ".key", ".p12", ".pfx", ".jks", ".keystore", ".cer", ".der",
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

        Set<String> sensitiveFilenames  = HygieneConfiguration.merge(
                DEFAULT_SENSITIVE_FILENAMES,  lower(cfg.getAdditionalSensitiveFilenames()));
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
                        + " — add '" + name + "' to .gitignore."));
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
            } else if (isSensitive(entry.getName(), filenames, extensions)
                    && !isPublicCertificateOnly(entry, userExtensions)) {
                candidates.add(ValidatorFileUtils.relativePath(projectRoot, entry));
            }
        }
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
     * {@code additionalSensitiveExtensions} is always reported by name, and so is a file that cannot be read as text
     * or that also holds a private key.
     */
    private static boolean isPublicCertificateOnly(File file, List<String> userExtensions) {
        String name = file.getName().toLowerCase(Locale.ROOT);
        if (CERTIFICATE_EXTENSIONS.stream().noneMatch(name::endsWith)) {
            return false;
        }
        if (userExtensions.stream().anyMatch(name::endsWith)) {
            return false;
        }
        String text = readText(file);
        if (text == null || text.contains("PRIVATE KEY")) {
            return false;
        }
        return text.contains("-----BEGIN CERTIFICATE-----") && withoutCertificates(text).isBlank();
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
        return text.replaceAll("(?s)-----BEGIN CERTIFICATE-----.*?-----END CERTIFICATE-----", "");
    }

    private static List<String> lower(List<String> names) {
        return names.stream().map(n -> n.toLowerCase(Locale.ROOT)).toList();
    }
}
