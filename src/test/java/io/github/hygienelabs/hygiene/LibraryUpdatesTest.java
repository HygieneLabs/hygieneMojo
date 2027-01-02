package io.github.hygienelabs.hygiene;

import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import io.github.hygienelabs.hygiene.validator.HiddenClassValidator.Jars;
import io.github.hygienelabs.hygiene.validator.HiddenClassValidator.Library;
import io.github.hygienelabs.hygiene.validator.HiddenClassValidator.Updates;
import org.apache.maven.artifact.repository.ArtifactRepository;
import org.apache.maven.execution.DefaultMavenExecutionRequest;
import org.apache.maven.execution.DefaultMavenExecutionResult;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Build;
import org.apache.maven.model.Parent;
import org.apache.maven.project.DefaultDependencyResolutionRequest;
import org.apache.maven.project.DependencyResolutionException;
import org.apache.maven.project.DependencyResolutionResult;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.apache.maven.project.ProjectBuildingException;
import org.apache.maven.project.ProjectBuildingRequest;
import org.apache.maven.project.ProjectBuildingResult;
import org.apache.maven.project.ProjectDependenciesResolver;
import org.eclipse.aether.DefaultRepositorySystemSession;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.graph.DefaultDependencyNode;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.graph.DependencyNode;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.transfer.ArtifactNotFoundException;
import org.eclipse.aether.transfer.ArtifactTransferException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static io.github.hygienelabs.hygiene.TestProjects.dependency;
import static io.github.hygienelabs.hygiene.TestProjects.project;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

// plays the part of maven. src/it/hidden-class has the real one
class LibraryUpdatesTest {

    private static final String SHARED_POMS = "maven.defaultProjectBuilder.disableGlobalModelCache";

    @TempDir
    Path directory;

    private Path root;
    private final HygieneConfiguration configuration = new HygieneConfiguration();
    private final DefaultMavenExecutionRequest request = new DefaultMavenExecutionRequest();
    // for maven, the old and the new module are equal
    private final Map<MavenProject, DependencyNode> graphs = new IdentityHashMap<>();
    private final Map<MavenProject, String> incomplete = new IdentityHashMap<>();
    private final Set<String> oldPoms = new TreeSet<>();
    private final List<RepositorySystemSession> sessions = new ArrayList<>();
    private final Map<String, Exception> failing = new HashMap<>();
    private final Set<String> askedRepositories = new TreeSet<>();
    private String oldPom;
    private ProjectBuildingException broken;
    private MavenProject now;
    private MavenProject before;
    private MavenSession session;

    private interface Answer {
        Object to(Object[] arguments) throws Exception;
    }

    @BeforeEach
    void setUp() throws Exception {
        root = Files.createDirectory(directory.resolve("repository"));
        TestGit.init(root);
        write(root, ".gitignore", "target/\n");
        write(root, "pom.xml", "<project>old</project>\n");
        write(root, "docs/pom.xml.txt", "not a pom\n");
        TestGit.commitAll(root);
        TestGit.git(root, "checkout", "-q", "-b", "change");
        write(root, "pom.xml", "<project>new</project>\n");

        now = module("demo");
        before = module("demo");
        modules(now);
    }

    private MavenProject module(String name) {
        MavenProject module = project(root);
        module.setArtifactId(name);
        module.setBuild(new Build());
        module.getBuild().setDirectory(root.resolve("target").toString());
        return module;
    }

    @SuppressWarnings("deprecation")
    private void modules(MavenProject... modules) {
        session = new MavenSession(null, new DefaultRepositorySystemSession(), request, new DefaultMavenExecutionResult());
        session.setProjects(List.of(modules));
        session.setAllProjects(List.of(modules));
    }

    private static <T> T fake(Class<T> type, String name, Answer answer) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, arguments) -> {
            if (method.getName().equals(name)) return answer.to(arguments);
            if (method.getReturnType() == List.class) return List.of();
            throw new UnsupportedOperationException(method.toString());
        }));
    }

    private LibraryUpdates libraries() {
        return new LibraryUpdates(session, fake(ProjectBuilder.class, "build", this::readOldPoms),
                fake(ProjectDependenciesResolver.class, "resolve", arguments -> graph((DefaultDependencyResolutionRequest) arguments[0])),
                fake(RepositorySystem.class, "resolveArtifacts", this::download));
    }

    private Object readOldPoms(Object[] arguments) throws Exception {
        assertThat(System.getProperty(SHARED_POMS)).isEqualTo("true");
        // without it, maven 4 takes the new bom for the old modules
        ProjectBuildingRequest reading = (ProjectBuildingRequest) arguments[2];
        assertThat(reading.getRemoteRepositories()).extracting(ArtifactRepository::getId).containsExactly("hygiene-old-poms");
        assertThat(session.getProjectBuildingRequest().getRemoteRepositories()).isEmpty();
        if (broken != null) throw broken;
        File pom = (File) ((List<?>) arguments[0]).get(0);
        try (Stream<Path> files = Files.walk(pom.getParentFile().toPath())) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                oldPoms.add(pom.getParentFile().toPath().relativize(file) + ": " + Files.readString(file).strip());
            }
        }
        before.setFile(pom);
        return List.of(fake(ProjectBuildingResult.class, "getProject", nothing -> before));
    }

    private DependencyResolutionResult graph(DefaultDependencyResolutionRequest asked) throws Exception {
        sessions.add(asked.getRepositorySession());
        if (asked.getMavenProject() == before) {
            File pom = asked.getRepositorySession().getWorkspaceReader().findArtifact(
                    new DefaultArtifact("com.example:demo:pom:1.0.0"));
            oldPom = Files.readString(pom.toPath());
        }
        // otherwise maven would download all jars
        assertThat(asked.getResolutionFilter().accept(null, List.of())).isFalse();
        DependencyResolutionResult result = fake(DependencyResolutionResult.class, "getDependencyGraph",
                arguments -> graphs.get(asked.getMavenProject()));
        String problem = incomplete.get(asked.getMavenProject());
        if (problem != null) throw new DependencyResolutionException(result, problem, null);
        return result;
    }

    private Object download(Object[] arguments) throws ArtifactResolutionException {
        List<ArtifactResult> results = new ArrayList<>();
        for (Object asked : (List<?>) arguments[1]) {
            ArtifactRequest wanted = (ArtifactRequest) asked;
            wanted.getRepositories().forEach(repository -> askedRepositories.add(repository.getId()));
            ArtifactResult result = new ArtifactResult(wanted);
            Exception problem = failing.get(wanted.getArtifact().toString());
            if (problem == null) {
                result.setArtifact(wanted.getArtifact().setFile(new File(wanted.getArtifact().toString())));
            } else {
                result.addException(problem);
            }
            results.add(result);
        }
        if (results.stream().allMatch(ArtifactResult::isResolved)) return results;
        throw new ArtifactResolutionException(results);
    }

    // group:name[:type[:classifier]]:version
    private static DefaultDependencyNode node(String artifact, DependencyNode... children) {
        DefaultDependencyNode node = new DefaultDependencyNode(new Dependency(new DefaultArtifact(artifact), "compile"));
        node.setChildren(List.of(children));
        return node;
    }

    // what the pom of the module has, and what that brings in
    private void uses(MavenProject module, DependencyNode... libraries) {
        graphs.put(module, node("com.example:" + module.getArtifactId() + ":1.0.0", libraries));
        for (DependencyNode library : libraries) {
            Artifact artifact = library.getArtifact();
            module.getDependencies().add(dependency(artifact.getGroupId(), artifact.getArtifactId(), artifact.getVersion()));
        }
    }

    private Updates updates() {
        return libraries().updates(ValidationContext.builder().project(now).configuration(configuration).build());
    }

    private List<String> changed() {
        Updates updates = updates();
        assertThat(updates.problems()).isEmpty();
        return updates.list().stream().map(update -> (update.before() == null ? "new" : update.before().version())
                + " > " + update.now()).toList();
    }

    @Test
    void findsALibraryThatAnotherOneBringsIn() {
        uses(before, node("org.lib:starter:1", node("org.lib:text:1.4"), node("org.lib:same:1")));
        uses(now, node("org.lib:starter:2", node("org.lib:text:1.5"), node("org.lib:same:1")));

        assertThat(changed()).containsExactly("1 > org.lib:starter 2", "1.4 > org.lib:text 1.5 (through org.lib:starter)");
        assertThat(oldPoms).containsExactly("pom.xml: <project>old</project>");
        assertThat(root.resolve("target/hygiene-old-poms")).doesNotExist();
        assertThat(System.getProperty(SHARED_POMS)).isNull();
    }

    @Test
    void theOldModulesAreNotMixedWithTheNewOnes() throws IOException {
        uses(before, node("org.lib:text:1"));
        uses(now, node("org.lib:text:2"));
        before.getModel().setParent(new Parent());
        System.setProperty(SHARED_POMS, "mine");
        try {
            assertThat(changed()).hasSize(1);
            assertThat(System.getProperty(SHARED_POMS)).isEqualTo("mine");
        } finally {
            System.clearProperty(SHARED_POMS);
        }

        RepositorySystemSession old = sessions.get(0);
        assertThat(old.getCache()).isNotNull().isNotSameAs(session.getRepositorySession().getCache());
        assertThat(sessions.get(1)).isSameAs(session.getRepositorySession());
        // without the parent, which maven could mix up too
        assertThat(oldPom).contains("<artifactId>demo</artifactId>", "<artifactId>text</artifactId>").doesNotContain("<parent>");
        assertThat(old.getWorkspaceReader().findArtifact(new DefaultArtifact("com.example:demo:1.0.0"))).isNull();
        assertThat(old.getWorkspaceReader().findArtifact(new DefaultArtifact("org.lib:text:pom:1"))).isNull();
        assertThat(old.getWorkspaceReader().findVersions(new DefaultArtifact("com.example:demo:pom:1.0.0"))).isEmpty();
        assertThat(old.getWorkspaceReader().getRepository().getContentType()).isEqualTo("old");
    }

    @Test
    void readsOnlyWhatIsALibrary() {
        DefaultDependencyNode system = node("org.lib:on-this-computer:1");
        system.setScope("system");
        DefaultDependencyNode circle = node("org.lib:circle:1");
        circle.setChildren(List.of(circle));
        uses(before);
        uses(now, system, circle, node("com.example:demo:1.0.0"), node("org.lib:parent:pom:1"),
                node("org.lib:text:jar:tests:1"), node("org.lib:text:1"));

        assertThat(changed()).containsExactly("new > org.lib:circle 1", "new > org.lib:text 1", "new > org.lib:text:tests 1");
    }

    @Test
    void comparesWithTheNewestOldVersion() {
        MavenProject app = module("app");
        modules(now, app);
        uses(before, node("org.lib:text:1.9"), node("org.lib:tool:1", node("org.lib:text:1.10")));
        uses(now, node("org.lib:tool:1", node("org.lib:text:1.11")), node("org.lib:text:1.9"));
        uses(app, node("org.lib:text:1.11"));

        assertThat(updates().list()).singleElement().satisfies(update -> {
            // the module that names it is a better place than the one that gets it through another library
            assertThat(update.now()).hasToString("org.lib:text 1.11");
            assertThat(update.now().module()).isSameAs(app);
            assertThat(update.before().version()).isEqualTo("1.10");
        });
    }

    @Test
    void aLibraryThatMovedIsInThePomWithItsOldName() {
        DefaultDependencyNode moved = node("org.new:text:2");
        moved.setRelocations(List.of(new DefaultArtifact("org.old:text:2")));
        uses(before);
        uses(now, moved, node("org.lib:unknown:1"));
        now.getDependencies().clear();
        org.apache.maven.model.Dependency inPom = dependency("org.old", "text", "2");
        now.getDependencies().add(inPom);

        Updates updates = updates();

        assertThat(updates.list()).extracting(update -> update.now().toString())
                .containsExactly("org.lib:unknown 1", "org.new:text 2 (through org.old:text)");
        assertThat(updates.list().get(1).now().dependency()).isSameAs(inPom);
    }

    @Test
    void everythingInANewProjectIsNew() throws Exception {
        Path project = root.resolve("new");
        write(root, "new/pom.xml", "<project/>");
        now = module("new");
        now.setFile(project.resolve("pom.xml").toFile());
        modules(now);
        uses(now, node("org.lib:text:1"));

        assertThat(changed()).containsExactly("new > org.lib:text 1");
    }

    @Test
    void nothingToDoWhenNoPomChanged() throws Exception {
        write(root, "pom.xml", "<project>old</project>\n");
        write(root, "docs/pom.xml", "<project>of another build</project>\n");

        assertThat(changed()).isEmpty();
        assertThat(sessions).isEmpty();
    }

    @Test
    void saysWhenTheBranchIsMissing() {
        configuration.setBaselineBranch("origin/gone");

        assertThat(updates().list()).isEmpty();
        assertThat(updates().problems()).singleElement().asString().contains("origin/gone", "shallow");
    }

    @Test
    void saysWhenTheOldPomsCannotBeRead() {
        broken = new ProjectBuildingException("demo", "Non-resolvable parent POM", (Throwable) null);

        assertThat(updates().list()).isEmpty();
        assertThat(updates().problems()).singleElement().asString()
                .contains("the poms of 'main' could not be read", "Non-resolvable parent POM");
        assertThat(root.resolve("target/hygiene-old-poms")).doesNotExist();
        assertThat(System.getProperty(SHARED_POMS)).isNull();
    }

    @Test
    void usesWhatMavenFoundWhenSomethingIsMissing() {
        MavenProject app = module("app");
        modules(now, app);
        uses(before);
        uses(now, node("org.lib:text:1"));
        incomplete.put(now, "Could not find\norg.lib:gone");

        Updates updates = updates();

        assertThat(updates.list()).extracting(update -> update.now().toString()).containsExactly("org.lib:text 1");
        assertThat(updates.problems()).singleElement().asString()
                .contains("the ones of demo 1.0.0 are not complete", "Could not find org.lib:gone");

        incomplete.put(app, "Could not find org.lib:gone");
        incomplete.put(before, "Could not find org.lib:gone");
        assertThat(updates().problems()).singleElement().asString()
                .contains("the ones of demo 1.0.0 and 1 more are not complete", "org.lib:gone");
    }

    private Library library(String name) {
        MavenProject old = new MavenProject() {
            @Override
            public List<RemoteRepository> getRemoteProjectRepositories() {
                return Stream.of("central", "hygiene-old-poms")
                        .map(id -> new RemoteRepository.Builder(id, "default", "file:///" + id).build()).toList();
            }
        };
        return new Library(name, "1", old, dependency("org.lib", "text", "1"));
    }

    private Jars download(String name) {
        Library library = library(name);
        return libraries().download(List.of(library)).get(library);
    }

    @Test
    void downloadsTheSourcesToo() {
        assertThat(download("org.lib:text")).isEqualTo(
                new Jars(new File("org.lib:text:jar:1"), new File("org.lib:text:jar:sources:1"), null));
        assertThat(download("org.lib:text:tests")).isEqualTo(
                new Jars(new File("org.lib:text:jar:tests:1"), new File("org.lib:text:jar:test-sources:1"), null));
        // the sources of a library for one operating system are in the normal source jar
        assertThat(download("org.lib:text:linux").sources()).isEqualTo(new File("org.lib:text:jar:sources:1"));
    }

    // the folder is deleted by then, and maven 3.6 would create it again
    @Test
    void looksForNoJarAmongTheOldPoms() {
        download("org.lib:text");

        assertThat(askedRepositories).containsExactly("central");
    }

    @Test
    void tellsAMissingSourceJarFromAProblem() {
        Artifact sources = new DefaultArtifact("org.lib:text:jar:sources:1");
        failing.put("org.lib:text:jar:sources:1", new ArtifactNotFoundException(sources, null));
        assertThat(download("org.lib:text")).isEqualTo(new Jars(new File("org.lib:text:jar:1"), null, null));

        failing.put("org.lib:text:jar:sources:1", new ArtifactTransferException(sources, null, "status code: 503"));
        assertThat(download("org.lib:text").problem()).contains("503");

        failing.put("org.lib:text:jar:sources:1", new ArtifactNotFoundException(sources, null));
        request.setOffline(true);
        assertThat(download("org.lib:text").problem()).contains("offline");
    }

    @Test
    void saysWhenTheJarIsMissing() {
        Artifact jar = new DefaultArtifact("org.lib:text:1");
        failing.put("org.lib:text:jar:1", new ArtifactNotFoundException(jar, null));

        assertThat(download("org.lib:text").problem()).contains("org.lib:text:jar:1");
        // the others still get checked
        Library other = library("org.lib:other");
        assertThat(libraries().download(List.of(library("org.lib:text"), other)).get(other).problem()).isNull();
    }
}
