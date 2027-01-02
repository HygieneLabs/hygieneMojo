package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import io.github.hygienelabs.hygiene.validator.HiddenClassValidator.Jars;
import io.github.hygienelabs.hygiene.validator.HiddenClassValidator.Libraries;
import io.github.hygienelabs.hygiene.validator.HiddenClassValidator.Library;
import io.github.hygienelabs.hygiene.validator.HiddenClassValidator.Update;
import io.github.hygienelabs.hygiene.validator.HiddenClassValidator.Updates;
import org.apache.maven.model.Dependency;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static io.github.hygienelabs.hygiene.TestProjects.dependency;
import static io.github.hygienelabs.hygiene.TestProjects.locationIn;
import static io.github.hygienelabs.hygiene.TestProjects.project;
import static org.assertj.core.api.Assertions.assertThat;

// src/it/hidden-class asks the real maven
class HiddenClassValidatorTest {

    private static final String[] WITH_SOURCE = {"a/Texts", "Texts.java"};
    private static final String SOURCE = "package a; class Texts {}";

    @TempDir
    Path root;

    private final HygieneConfiguration configuration = new HygieneConfiguration();
    private final List<Update> updates = new ArrayList<>();
    private final List<String> problems = new ArrayList<>();
    private final Map<Library, Jars> jars = new HashMap<>();
    private final List<List<String>> downloads = new ArrayList<>();
    private MavenProject app;

    @BeforeEach
    void setUp() throws Exception {
        configuration.setCheckHiddenClasses(true);
        Files.createDirectories(root.resolve("app"));
        Files.writeString(root.resolve("app/pom.xml"), "<project/>");
        app = project(root.resolve("app"));
    }

    private List<Finding> validate() {
        return new HiddenClassValidator(new Libraries() {
            @Override
            public Updates updates(ValidationContext context) {
                return new Updates(updates, problems);
            }

            @Override
            public Map<Library, Jars> download(Collection<Library> libraries) {
                downloads.add(libraries.stream().map(Library::toString).toList());
                return libraries.stream().collect(Collectors.toMap(library -> library, jars::get));
            }
        }).validate(ValidationContext.builder().project(project(root)).configuration(configuration).build());
    }

    private List<String> messages() {
        return validate().stream().map(finding -> finding.severity() + " " + finding.message()).toList();
    }

    private Library library(String version, String... classes) throws IOException {
        Library library = new Library("com.example:text", version, app, dependency("com.example", "text", version));
        File jar = TestJars.classes(root.resolve("jars/" + version + ".jar"), classes);
        jars.put(library, new Jars(jar, TestJars.texts(root.resolve("jars/" + version + "-sources.jar"),
                "a/Texts.java", SOURCE), null));
        return library;
    }

    private Library withoutSources(Library library) {
        jars.put(library, new Jars(jars.get(library).jar(), null, null));
        return library;
    }

    private static String[] and(String... classes) {
        return Stream.concat(Stream.of(WITH_SOURCE), Stream.of(classes)).toArray(String[]::new);
    }

    @Test
    void offByDefault() {
        assertThat(new HygieneConfiguration().isCheckHiddenClasses()).isFalse();

        configuration.setCheckHiddenClasses(false);
        problems.add("not asked");
        assertThat(validate()).isEmpty();
    }

    @Test
    void reportsAClassThatTheOldVersionDidNotHave() throws IOException {
        Dependency starter = dependency("com.example", "starter", "3");
        starter.setLocation("version", locationIn(root.resolve("app/pom.xml"), 12));
        Library now = library("1.1", and("a/Loader", "Texts.java"));
        Library through = new Library(now.name(), now.version(), app, starter);
        jars.put(through, jars.get(now));
        updates.add(new Update(through, library("1.0", WITH_SOURCE)));

        assertThat(validate()).singleElement().satisfies(finding -> {
            assertThat(finding.severity()).isEqualTo(Severity.WARNING);
            assertThat(finding.ruleId()).isEqualTo("HM-DEP-006");
            assertThat(finding.message()).isEqualTo("com.example:text 1.1 (through com.example:starter) "
                    + "has 1 class without source that 1.0 didn't have: a/Loader.class");
            assertThat(finding.location().filePath()).isEqualTo("app/pom.xml");
            assertThat(finding.location().startLine()).isEqualTo(12);
        });
    }

    @Test
    void quietWhenTheSourceIsComplete() throws IOException {
        updates.add(new Update(library("1.1", WITH_SOURCE), library("1.0", WITH_SOURCE)));

        assertThat(validate()).isEmpty();
        // the old version is only needed when something is missing
        assertThat(downloads).containsExactly(List.of("com.example:text 1.1"));
    }

    @Test
    void nothingToDownloadWithoutAnUpdate() {
        assertThat(validate()).isEmpty();
        assertThat(downloads).isEmpty();
    }

    @Test
    void quietAboutWhatTheOldVersionHadToo() throws IOException {
        updates.add(new Update(library("1.1", and("shaded/v1_1/Copy", "Copy.java")),
                library("1.0", and("shaded/v1_0/Copy", "Copy.java"))));

        assertThat(validate()).isEmpty();
    }

    @Test
    void reportsASourceJarThatIsGone() throws IOException {
        updates.add(new Update(withoutSources(library("1.1", WITH_SOURCE)), library("1.0", WITH_SOURCE)));

        assertThat(messages()).containsExactly(
                "WARNING com.example:text 1.1 has no source for its classes, 1.0 had it");
    }

    @Test
    void quietWhenTheLibraryNeverHasSource() throws IOException {
        updates.add(new Update(withoutSources(library("1.1", WITH_SOURCE)), withoutSources(library("1.0", WITH_SOURCE))));
        // a source jar was added, but doesn't have everything
        updates.add(new Update(library("2.1", and("a/Loader", "Loader.java")), withoutSources(library("2.0", WITH_SOURCE))));

        assertThat(validate()).isEmpty();
    }

    @Test
    void onlyMentionsALibraryThatIsNew() throws IOException {
        updates.add(new Update(withoutSources(library("1.0", WITH_SOURCE)), null));
        updates.add(new Update(library("2.0", and("a/Loader", "Loader.java", "a/Other", "Other.java")), null));

        assertThat(messages()).containsExactly(
                "INFO com.example:text 1.0 is new in this project and has no source for its classes",
                "INFO com.example:text 2.0 is new in this project and has 2 classes without source: a/Loader.class, a/Other.class");
    }

    @Test
    void showsOnlyTheFirstClasses() throws IOException {
        updates.add(new Update(library("1.1", and(IntStream.rangeClosed(1, 7).boxed()
                .flatMap(i -> Stream.of("a/" + (char) ('A' + i), "X.java")).toArray(String[]::new))), library("1.0", WITH_SOURCE)));

        assertThat(messages()).singleElement().asString()
                .endsWith(
                        "has 7 classes without source that 1.0 didn't have: a/B.class, a/C.class, a/D.class, a/E.class, a/F.class and 2 more");
    }

    @Test
    void aNameCannotAddALineToTheLog() throws IOException {
        updates.add(new Update(library("1.1", and("a/Evil\n[INFO] BUILD SUCCESS\u202e", "X.java")), library("1.0", WITH_SOURCE)));

        assertThat(messages()).singleElement().asString().endsWith(": a/Evil?[INFO] BUILD SUCCESS?.class");
    }

    @Test
    void saysWhatCouldNotBeChecked() throws IOException {
        problems.add("git could not compare\nwith 'main'");
        Library noDownload = library("1.1", WITH_SOURCE);
        jars.put(noDownload, new Jars(null, null, "No access to https://joe:hunter2hunter2@repo.example.com/maven"));
        Library broken = library("2.1", WITH_SOURCE);
        Files.writeString(jars.get(broken).jar().toPath(), "<html>Sign in</html>");
        updates.add(new Update(noDownload, null));
        updates.add(new Update(broken, null));

        assertThat(messages()).satisfiesExactly(
                first -> assertThat(first).isEqualTo("INFO Libraries were not checked for classes without source: "
                        + "git could not compare?with 'main'"),
                second -> assertThat(second).startsWith("INFO Not checked for classes without source: ")
                        .contains("com.example:text 1.1", "com.example:text 2.1").doesNotContain("hunter2"));
    }

    @Test
    void saysThatTheOldVersionIsMissing() throws IOException {
        Library before = library("1.0", WITH_SOURCE);
        jars.put(before, new Jars(null, null, "Maven is offline"));
        updates.add(new Update(library("1.1", and("a/Loader", "Loader.java")), before));

        assertThat(messages()).containsExactly(
                "INFO Not checked for classes without source: com.example:text 1.0. Maven is offline");
    }

    @Test
    void knowsWhetherThePomNamesTheLibrary() {
        Dependency text = dependency("com.example", "text", "1");
        assertThat(new Library("com.example:text", "1", app, text).isDirect()).isTrue();
        assertThat(new Library("com.example:text:tests", "1", app, text)).hasToString("com.example:text:tests 1");
        assertThat(new Library("com.example:text-more", "1", app, text))
                .hasToString("com.example:text-more 1 (through com.example:text)");
    }
}
