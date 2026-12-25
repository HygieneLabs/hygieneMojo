package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ConventionalCommitValidator implements HygieneValidator {

    static final String RULE_ID = "HM-SCM-001";

    static final List<String> DEFAULT_TYPES = List.of(
            "feat", "fix", "docs", "style", "refactor", "perf",
            "test", "build", "ci", "chore", "revert"
    );

    private static final Pattern CONVENTIONAL = Pattern.compile(
            "^(\\w+)(?:\\(([\\w\\-./ ]+)\\))?(!)?: (\\S.*)$");

    private static final int MAX_SUBJECT = 72;

    @Override
    public ValidationScope scope() {
        return ValidationScope.ROOT_ONLY;
    }

    @Override
    public List<Finding> validate(ValidationContext context) {
        HygieneConfiguration cfg = context.getConfiguration();
        if (!cfg.isValidateCommits()) return List.of();

        List<String> subjects = recentSubjects(
                context.getProjectRoot(),
                cfg.getCommitCheckCount(),
                cfg.isBaseline() ? cfg.getBaselineBranch() : null);
        if (subjects == null) {
            return List.of(Finding.of(Severity.INFO, getClass().getSimpleName(),
                    "Not a Git repository (or git is not on the PATH) — skipping commit message validation.",
                    RULE_ID));
        }

        List<String> allowed = cfg.getAllowedCommitTypes().isEmpty()
                ? DEFAULT_TYPES
                : cfg.getAllowedCommitTypes().stream().map(t -> t.toLowerCase(Locale.ROOT)).toList();
        return checkSubjects(subjects, allowed);
    }

    List<Finding> checkSubjects(List<String> subjects, List<String> allowedTypes) {
        List<Finding> findings = new ArrayList<>();
        for (String raw : subjects) {
            String subject = raw.strip();
            if (subject.isEmpty() || isGenerated(subject)) continue;

            Matcher m = CONVENTIONAL.matcher(subject);
            if (!m.matches()) {
                findings.add(Finding.of(Severity.WARNING, getClass().getSimpleName(),
                        "Non-conventional commit: \"" + truncate(subject)
                                + "\" — expected format: type(scope): description",
                        RULE_ID));
                continue;
            }

            String type = m.group(1).toLowerCase(Locale.ROOT);
            if (!allowedTypes.contains(type)) {
                findings.add(Finding.of(Severity.WARNING, getClass().getSimpleName(),
                        "Unknown commit type '" + m.group(1) + "' in \"" + truncate(subject)
                                + "\" — allowed types: " + allowedTypes,
                        RULE_ID));
            }
        }
        return List.copyOf(findings);
    }

    // messages git writes itself, not worth flagging
    private static boolean isGenerated(String subject) {
        return subject.startsWith("Merge ") || subject.startsWith("Revert \"");
    }

    // null means git is unavailable or this is not a work tree
    static List<String> recentSubjects(File dir, int count) {
        return recentSubjects(dir, count, null);
    }

    /**
     * Reads the newest commit subjects, or in baseline mode only the ones the baseline branch does
     * not have yet. When the branch cannot be found, for example in a shallow clone, every commit
     * is read as before.
     */
    static List<String> recentSubjects(File dir, int count, String baselineBranch) {
        try {
            List<String> args = new ArrayList<>(
                    List.of("-c", "log.showSignature=false",
                            "log", "--no-merges", "--format=%s", "-n", String.valueOf(count)));
            String base = baselineBranch == null ? null : mergeBaseQuietly(dir, baselineBranch);
            if (base != null) {
                args.add(base + "..HEAD");
            }
            // only the output of log is read: its warnings and errors go to stderr and are not commit messages
            ProcessBuilder git = Commands.git(dir, args)
                    .redirectError(ProcessBuilder.Redirect.DISCARD);
            Commands.Result result = Commands.run(git, Commands.TIMEOUT).orElse(null);
            if (result == null) return null;
            if (result.exitCode() != 0) {
                // a fresh repo with no commits yet is still a repo
                return isWorkTreeWithoutCommits(dir) ? List.of() : null;
            }
            return result.output().lines().filter(s -> !s.isBlank()).toList();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    // a work tree whose HEAD does not resolve yet; a folder outside any repository is not one
    private static boolean isWorkTreeWithoutCommits(File dir) throws IOException, InterruptedException {
        String inside = Commands.gitOutput(dir, "rev-parse", "--is-inside-work-tree");
        return inside != null && "true".equals(inside.strip())
                && Commands.gitOutput(dir, "rev-parse", "--verify", "-q", "HEAD") == null;
    }

    private static String mergeBaseQuietly(File dir, String branch) {
        try {
            String base = GitDiff.mergeBase(dir, branch);
            return base == null || base.isBlank() ? null : base;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String truncate(String s) {
        return s.length() <= MAX_SUBJECT ? s : s.substring(0, MAX_SUBJECT - 3) + "...";
    }
}
