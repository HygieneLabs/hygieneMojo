package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.TestGit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

class ChangesSinceTest {

    @TempDir
    Path directory;

    private Path root;

    @BeforeEach
    void setUp() throws Exception {
        root = Files.createDirectory(directory.resolve("repository"));
        TestGit.init(root);
        write(root, "A.java", "old A\n");
        write(root, "gone/B with ü.java", "old B\n");
        write(root, "C.java", "old C\n");
        write(root, "same.txt", "same\n");
        write(root, ".gitignore", "*.class\n");
        TestGit.commitAll(root);
        TestGit.git(root, "checkout", "-q", "-b", "change");
    }

    private ChangesSince changes() {
        return ChangesSince.read(root.toFile(), "main").orElseThrow();
    }

    @Test
    void knowsCommittedChangesAndOthers() throws Exception {
        write(root, "A.java", "new A\n");
        write(root, "gone/moved.java", "old B\n");
        Files.delete(root.resolve("gone/B with ü.java"));
        TestGit.commitAll(root);
        write(root, "C.java", "new C\n");
        write(root, "untracked.java", "new\n");
        write(root, "A.class", "ignored\n");

        ChangesSince changes = changes();

        assertThat(changes.before()).containsExactly("A.java", "C.java", "gone/B with ü.java");
        assertThat(changes.now()).containsExactly("A.java", "C.java", "gone/moved.java", "untracked.java");
        assertThat(changes.commit()).hasSize(40);
        // also from a folder further down
        assertThat(ChangesSince.read(root.resolve("gone").toFile(), "main")).contains(changes);
    }

    @Test
    void nothingChanged() {
        assertThat(changes().before()).isEmpty();
        assertThat(changes().now()).isEmpty();
        assertThat(changes().commitSubjects()).hasValue(List.of());
    }

    @Test
    void doesNotCompareWithWhatMainGotLater() throws Exception {
        TestGit.git(root, "checkout", "-q", "main");
        write(root, "later.java", "x\n");
        TestGit.commitAll(root);
        TestGit.git(root, "checkout", "-q", "change");
        write(root, "A.java", "new A\n");

        assertThat(changes().now()).containsExactly("A.java");
    }

    @Test
    void writesTheOldVersionsAndLeavesTheRepositoryAlone() throws Exception {
        write(root, "A.java", "new A\n");
        TestGit.git(root, "add", "A.java");
        write(root, "A.java", "newer A\n");
        Files.delete(root.resolve("gone/B with ü.java"));
        byte[] index = Files.readAllBytes(root.resolve(".git/index"));
        Path old = directory.resolve("old");

        assertThat(changes().writeOldVersions(List.of("A.java", "gone/B with ü.java"), old)).isTrue();

        assertThat(old.resolve("A.java")).hasContent("old A");
        assertThat(old.resolve("gone/B with ü.java")).hasContent("old B");
        try (var files = Files.list(old)) {
            assertThat(files.map(file -> file.getFileName().toString())).containsExactlyInAnyOrder("A.java", "gone");
        }
        assertThat(root.resolve("A.java")).hasContent("newer A");
        assertThat(root.resolve(".git/index")).hasBinaryContent(index);
        assertThat(changes().writeOldVersions(List.of(), directory.resolve("nothing"))).isTrue();
        assertThat(directory.resolve("nothing")).doesNotExist();
    }

    @Test
    void writesAllOldFilesWithAName() throws Exception {
        TestGit.git(root, "checkout", "-q", "main");
        write(root, "pom.xml", "old\n");
        write(root, "a b/ü/pom.xml", "old module\n");
        write(root, "a b/not-pom.xml", "x\n");
        TestGit.commitAll(root);
        TestGit.git(root, "checkout", "-q", "-b", "other");
        // one is changed, one is gone, and one is new
        write(root, "pom.xml", "new\n");
        Files.delete(root.resolve("a b/ü/pom.xml"));
        write(root, "new/pom.xml", "new module\n");
        Path old = directory.resolve("old");

        assertThat(changes().writeOldFilesNamed(Set.of("pom.xml"), old)).isTrue();

        assertThat(old.resolve("pom.xml")).hasContent("old");
        assertThat(old.resolve("a b/ü/pom.xml")).hasContent("old module");
        assertThat(old.resolve("a b/not-pom.xml")).doesNotExist();
        assertThat(old.resolve("new")).doesNotExist();
    }

    @Test
    void saysWhenGitCannotWriteTheOldVersions() {
        ChangesSince unknownCommit = new ChangesSince(root, "0".repeat(40), changes().before(), changes().now());

        assertThat(unknownCommit.writeOldVersions(List.of("A.java"), directory.resolve("old"))).isFalse();
        assertThat(unknownCommit.writeOldFilesNamed(Set.of("A.java"), directory.resolve("old"))).isFalse();
    }

    @Test
    void readsTheSubjectsOfTheCommits() throws Exception {
        TestGit.commit(root, "docs: one\n\nwith a body");
        TestGit.commit(root, "fix: two");

        assertThat(changes().commitSubjects()).hasValue(List.of("fix: two", "docs: one"));
    }

    @Test
    void doesNotGuessTheCommitsOfAShallowClone() throws Exception {
        TestGit.commit(root, "fix: one");
        TestGit.commit(root, "docs: two");
        Path clone = directory.resolve("clone");
        TestGit.git(directory, "clone", "-q", "--depth", "1", "--no-single-branch", "--branch", "change",
                root.toUri().toString(), clone.toString());
        TestGit.git(clone, "branch", "main", "change");

        ChangesSince changes = ChangesSince.read(clone.toFile(), "main").orElseThrow();

        assertThat(changes.commitSubjects()).isEmpty();
    }

    @Test
    void knowsWhatIsCommitted() throws Exception {
        write(root, "A.java", "new A\n");
        TestGit.commitAll(root);
        write(root, "C.java", "new C\n");
        write(root, "untracked.java", "new\n");

        assertThat(changes().areCommitted(List.of("A.java", "same.txt"))).isTrue();
        assertThat(changes().areCommitted(List.of("A.java", "C.java"))).isFalse();
        assertThat(changes().areCommitted(List.of("untracked.java"))).isFalse();
    }

    @Test
    void isEmptyWhenGitCannotTell() {
        assertThat(ChangesSince.read(root.toFile(), "develop")).isEmpty();
        assertThat(ChangesSince.read(directory.toFile(), "main")).isEmpty();
        assertThat(ChangesSince.read(directory.resolve("missing").toFile(), "main")).isEmpty();
    }
}
