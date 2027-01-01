package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.ValidationContext;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class GitDiff {

    private GitDiff() {}

    // absolute paths of files that differ from the merge base, uncommitted and untracked ones included.
    // files that are new, renamed or binary have no entry in lines
    public record Changes(Set<Path> files, Map<Path, BitSet> lines) {

        public boolean contains(Path file) {
            return files.contains(file);
        }

        public boolean contains(Path file, int startLine, int endLine) {
            if (!files.contains(file)) return false;
            BitSet changed = lines.get(file);
            if (changed == null) return true;
            int next = changed.nextSetBit(startLine);
            return next >= 0 && next <= endLine;
        }
    }

    /**
     * The changes in the repository of a module since the baseline branch. The answer is kept for the other
     * modules of the build, because git needs seconds for a large difference.
     *
     * @param context the module being checked
     * @return the changes, or empty when git could not tell
     */
    @SuppressWarnings("unchecked")
    public static Optional<Changes> shared(ValidationContext context) {
        // a module can load the plugin with its own class loader, so only jdk types are kept
        File repository = repository(context.getProjectRoot());
        String branch = context.getConfiguration().getBaselineBranch();
        String key = GitDiff.class.getName() + " " + branch + " " + repository;
        MavenProject root = context.getReactorRoot();
        synchronized (root) {
            Object[] known = (Object[]) root.getContextValue(key);
            if (known == null) {
                known = changes(repository, branch).map(c -> new Object[]{c.files(), c.lines()}).orElse(new Object[0]);
                root.setContextValue(key, known);
            }
            return known.length == 0 ? Optional.empty()
                    : Optional.of(new Changes((Set<Path>) known[0], (Map<Path, BitSet>) known[1]));
        }
    }

    // the closest folder with a .git, so that git doesn't have to be asked for it
    private static File repository(File directory) {
        File start;
        try {
            // git follows links too, a linked module can be in another repository
            start = directory.toPath().toRealPath().toFile();
        } catch (IOException e) {
            start = directory.getAbsoluteFile();
        }
        for (File dir = start; dir != null; dir = dir.getParentFile()) {
            if (new File(dir, ".git").exists()) return dir;
        }
        return directory;
    }

    // empty optional means git could not tell, which is not the same as nothing changed
    public static Optional<Changes> changes(File projectRoot, String baselineBranch) {
        try {
            String topLevel = Commands.gitOutput(projectRoot, "rev-parse", "--show-toplevel");
            if (topLevel == null) return Optional.empty();
            Path root = Path.of(topLevel.strip()).toRealPath();

            String base = mergeBase(projectRoot, baselineBranch);
            if (base == null) return Optional.empty();

            String names = Commands.gitOutput(root.toFile(), "diff", "--name-only", "-z", "--diff-filter=ACMRT", base);
            String untracked = Commands.gitOutput(root.toFile(), "ls-files", "--others", "--exclude-standard", "-z");
            String diff = gitDiffLines(root.toFile(), List.of("diff"), List.of(base));
            if (names == null || untracked == null || diff == null) return Optional.empty();

            Set<Path> files = new HashSet<>();
            Map<Path, BitSet> lines = new HashMap<>();
            DiffLines parsed = DiffLines.parse(diff);
            for (String path : (names + untracked).split("\0")) {
                if (path.isEmpty()) continue;
                Path file = root.resolve(path).normalize();
                files.add(file);
                if (parsed.covers(path)) lines.put(file, new BitSet());
            }
            for (DiffLines.Added added : parsed.added()) {
                lines.computeIfAbsent(root.resolve(added.path()).normalize(), p -> new BitSet()).set(added.line());
            }
            return Optional.of(new Changes(files, lines));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    // null when there is no such branch, or the clone is too shallow to tell
    static String mergeBase(File projectRoot, String branch) throws IOException, InterruptedException {
        String base = Commands.gitOutput(projectRoot, "merge-base", branch, "HEAD");
        // a ci checkout usually has only the remote-tracking branch
        if (base == null) base = Commands.gitOutput(projectRoot, "merge-base", "origin/" + branch, "HEAD");
        return base == null ? null : base.strip();
    }

    static String gitDiffLines(File directory, List<String> command, List<String> arguments)
            throws IOException, InterruptedException {
        // quoted names would not match the ones on disk
        List<String> args = new ArrayList<>(List.of("-c", "core.quotePath=false"));
        args.addAll(command);
        args.addAll(DiffLines.OPTIONS);
        args.addAll(arguments);
        return Commands.gitOutput(directory, args.toArray(String[]::new));
    }
}
