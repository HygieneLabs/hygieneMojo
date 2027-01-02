package io.github.hygienelabs.hygiene.validator;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Which files are different since a branch, uncommitted and untracked ones included. All paths are the ones that
 * git uses, below the root of the repository and with forward slashes.
 *
 * @param root the root of the repository
 * @param commit the commit that both have in common
 * @param before the files whose old version is gone or changed
 * @param now the files that are new or changed
 */
public record ChangesSince(Path root, String commit, SortedSet<String> before, SortedSet<String> now) {

    /** Empty when git can't tell, for example because the clone has no history. */
    public static Optional<ChangesSince> read(File directory, String branch) {
        return ask(() -> {
            String topLevel = Commands.gitOutput(directory, "rev-parse", "--show-toplevel");
            String commit = GitDiff.mergeBase(directory, branch);
            if (topLevel == null || commit == null) return null;
            Path root = Path.of(topLevel.strip()).toRealPath();

            // a renamed file is an old one and a new one here, its classes have other names too
            String changed = Commands.gitOutput(root.toFile(), "diff", "--name-status", "-z", "--no-renames", commit);
            String untracked = untracked(root);
            if (changed == null || untracked == null) return null;

            SortedSet<String> before = new TreeSet<>();
            SortedSet<String> now = new TreeSet<>(names(untracked));
            String[] parts = changed.split("\0");
            for (int i = 0; i + 1 < parts.length; i += 2) {
                if (!parts[i].equals("A")) before.add(parts[i + 1]);
                if (!parts[i].equals("D")) now.add(parts[i + 1]);
            }
            return new ChangesSince(root, commit, before, now);
        });
    }

    /** Writes the old versions of some files into a folder, false when git couldn't. */
    public boolean writeOldVersions(Collection<String> files, Path directory) {
        if (files.isEmpty()) return true;
        return ask(() -> {
            Files.createDirectories(directory);
            Path names = Files.writeString(directory.resolve("files"), String.join("\0", files) + "\0");
            // an index of its own, the one of the user stays as it is
            Path index = directory.resolve("index").toAbsolutePath();
            boolean written = git(List.of("read-tree", commit), index, names)
                    && git(List.of("checkout-index", "-z", "--stdin", "--prefix=" + directory.toAbsolutePath() + "/"),
                            index, names);
            Files.delete(names);
            Files.deleteIfExists(index);
            return written;
        }).orElse(false);
    }

    /** Writes all old files with one of these names into a folder, in whatever folder they were. False when git couldn't. */
    public boolean writeOldFilesNamed(Set<String> fileNames, Path directory) {
        return ask(() -> {
            String all = Commands.gitOutput(root.toFile(), "ls-tree", "-r", "--name-only", "-z", commit);
            return all == null ? null : writeOldVersions(names(all).stream()
                    .filter(path -> fileNames.contains(path.substring(path.lastIndexOf('/') + 1))).toList(), directory);
        }).orElse(false);
    }

    /** The subjects of all commits since the branch. Empty when this clone doesn't have all of them. */
    public Optional<List<String>> commitSubjects() {
        return ask(() -> {
            String shallow = Commands.gitOutput(root.toFile(), "rev-parse", "--is-shallow-repository");
            if (shallow == null || !shallow.strip().equals("false")) return null;
            String subjects = Commands.gitOutput(root.toFile(), "-c", "log.showSignature=false",
                    "log", "--no-merges", "--format=%s", commit + "..HEAD");
            return subjects == null ? null : subjects.lines().toList();
        });
    }

    /** Whether a commit has the current version of all these files. */
    public boolean areCommitted(Collection<String> files) {
        return ask(() -> {
            String changed = Commands.gitOutput(root.toFile(), "diff", "--name-only", "-z", "HEAD");
            String untracked = untracked(root);
            if (changed == null || untracked == null) return null;
            Set<String> open = new TreeSet<>(names(changed + untracked));
            return files.stream().noneMatch(open::contains);
        }).orElse(false);
    }

    private static String untracked(Path root) throws IOException, InterruptedException {
        return Commands.gitOutput(root.toFile(), "ls-files", "--others", "--exclude-standard", "-z");
    }

    private static List<String> names(String output) {
        return List.of(output.split("\0")).stream().filter(name -> !name.isEmpty()).toList();
    }

    private boolean git(List<String> arguments, Path index, Path input) throws IOException, InterruptedException {
        ProcessBuilder command = Commands.git(root.toFile(), arguments)
                .redirectInput(input.toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD);
        command.environment().put("GIT_INDEX_FILE", index.toString());
        return Commands.run(command, Commands.TIMEOUT).filter(result -> result.exitCode() == 0).isPresent();
    }

    private interface Question<T> {
        // null when git has no answer
        T answer() throws IOException, InterruptedException;
    }

    private static <T> Optional<T> ask(Question<T> question) {
        try {
            return Optional.ofNullable(question.answer());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }
}
