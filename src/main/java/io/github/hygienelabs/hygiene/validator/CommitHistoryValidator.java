package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// secrets that a branch added and removed again. the files look clean, but the commit still has them
public final class CommitHistoryValidator implements HygieneValidator {

    static final String RULE_ID = "HM-SEC-004";

    @Override
    public ValidationScope scope() {
        return ValidationScope.ROOT_ONLY;
    }

    @Override
    public List<Finding> validate(ValidationContext context) {
        HygieneConfiguration cfg = context.getConfiguration();
        if (!cfg.isScanCommitHistory()) return List.of();

        File root = context.getProjectRoot();
        try {
            String base = GitDiff.mergeBase(root, cfg.getBaselineBranch());
            String log = base == null ? null : GitDiff.gitDiffLines(root,
                    List.of("-c", "log.showSignature=false", "log", "-p", "--reverse", "--no-renames", "--relative"),
                    List.of(DiffLines.COMMIT_FORMAT, base + "..HEAD"));
            if (log == null) return List.of(notCompared(cfg.getBaselineBranch()));
            Set<String> reported = new HashSet<>();
            List<Finding> findings = new ArrayList<>(scan(context, DiffLines.parse(log).added(), reported));
            scanAddedSensitiveFiles(context, root, base, reported, findings);
            return List.copyOf(findings);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return List.of(notCompared(cfg.getBaselineBranch()));
        } catch (IOException e) {
            return List.of(notCompared(cfg.getBaselineBranch()));
        }
    }

    private List<Finding> scan(ValidationContext context, List<DiffLines.Added> added, Set<String> reported) {
        List<Finding> findings = new ArrayList<>();
        Set<String> committed = Set.copyOf(RepositoryFiles.list(context));
        Map<String, Set<String>> current = new HashMap<>();
        Set<String> seen = new HashSet<>();

        for (int i = 0; i < added.size(); i++) {
            DiffLines.Added line = added.get(i);
            String path = line.path();
            if (!HardcodedSecretValidator.isScanned(path, context.getConfiguration()) || isSkipped(path, context)) continue;

            String next = i + 1 < added.size() && added.get(i + 1).line() == line.line() + 1 ? added.get(i + 1).text() : "";
            String match = SecretPatterns.match(path, line.text(), next, false);
            if (match == null || !seen.add(path + "\0" + line.text().strip())) continue;

            // still there, so the scan of the files reports it. a file that git ignores by now is not scanned
            if (committed.contains(path)
                    && current.computeIfAbsent(path, p -> lines(context, p)).contains(line.text().strip())) continue;

            reported.add(path);
            findings.add(Finding.of(Severity.ERROR, getClass().getSimpleName(),
                    "Commit " + line.commit() + " added a potential secret to " + path + ":" + line.line()
                            + " that was removed later — matched pattern: " + match
                            + ". It is still in the history: replace the credential, and squash or rewrite"
                            + " the commits before they are merged.",
                    RULE_ID, committed.contains(path) ? FindingLocation.file(path) : null));
        }
        return List.copyOf(findings);
    }

    // a sensitive file by name, added or changed and then removed again, or replaced by a public
    // certificate. its content may match no secret pattern, and a binary keystore has no added
    // lines at all, so the diff above never sees it
    private void scanAddedSensitiveFiles(ValidationContext context, File root, String base,
                                         Set<String> reported, List<Finding> findings)
            throws IOException, InterruptedException {
        String log = GitDiff.gitDiffLines(root,
                List.of("-c", "log.showSignature=false", "log", "--diff-filter=AM", "--name-only",
                        "--reverse", "--no-renames", "--relative"),
                List.of(DiffLines.COMMIT_FORMAT, base + "..HEAD"));
        if (log == null) return;

        Set<String> committed = Set.copyOf(RepositoryFiles.list(context));
        String commit = null;
        for (String line : log.lines().toList()) {
            if (!line.isEmpty() && line.charAt(0) == 0) {
                commit = line.substring(1).strip();
                continue;
            }
            String path = line.strip();
            // already reported above, a test fixture or a skipped directory is not reported again
            if (path.isEmpty() || reported.contains(path)
                    || isSkipped(path, context) || RepositoryFiles.isTestSource(path)
                    || !SensitiveFileValidator.isSensitiveFile(path, context.getConfiguration())) continue;
            // A current sensitive file is reported by HM-SEC-003. If only public PEM blocks
            // remain, check for older private material in the same file.
            if (committed.contains(path) && !SensitiveFileValidator.containsOnlyPublicPemBlocks(path,
                    String.join("\n", RepositoryFiles.readLines(context, path)),
                    context.getConfiguration())) continue;

            String content = commit == null ? null
                    : Commands.gitOutput(root, "show", commit + ":./" + path);
            if (SensitiveFileValidator.containsOnlyPublicPemBlocks(path, content,
                    context.getConfiguration())) continue;
            reported.add(path);
            findings.add(Finding.of(Severity.ERROR, getClass().getSimpleName(),
                    "Commit " + commit + " had the sensitive file " + path
                            + " with content that was removed later. It is still in the history: replace the credential,"
                            + " and squash or rewrite the commits before they are merged.",
                    RULE_ID, null));
        }
    }

    private static Set<String> lines(ValidationContext context, String path) {
        Set<String> lines = new HashSet<>();
        for (String line : RepositoryFiles.readLines(context, path)) lines.add(line.strip());
        return lines;
    }

    private static boolean isSkipped(String path, ValidationContext context) {
        // every directory on the way, a/b/target is a package when a/b is src/...
        for (int end = path.indexOf('/'); end > 0; end = path.indexOf('/', end + 1)) {
            if (RepositoryFiles.isSkippedDirectory(path.substring(0, end), context)) return true;
        }
        return false;
    }

    private Finding notCompared(String branch) {
        return Finding.of(Severity.INFO, getClass().getSimpleName(),
                "Commits were not checked for secrets: could not compare with '" + branch
                        + "'. Is the branch fetched? CI checkouts are often shallow.",
                RULE_ID);
    }
}
