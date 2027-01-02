package io.github.hygienelabs.hygiene;

import io.github.hygienelabs.hygiene.model.ValidationContext;
import io.github.hygienelabs.hygiene.validator.ChangesSince;
import io.github.hygienelabs.hygiene.validator.HiddenClassValidator.Jars;
import io.github.hygienelabs.hygiene.validator.HiddenClassValidator.Libraries;
import io.github.hygienelabs.hygiene.validator.HiddenClassValidator.Library;
import io.github.hygienelabs.hygiene.validator.HiddenClassValidator.Update;
import io.github.hygienelabs.hygiene.validator.HiddenClassValidator.Updates;
import org.apache.maven.artifact.repository.ArtifactRepository;
import org.apache.maven.artifact.repository.ArtifactRepositoryPolicy;
import org.apache.maven.artifact.repository.MavenArtifactRepository;
import org.apache.maven.artifact.repository.layout.DefaultRepositoryLayout;
import org.apache.maven.artifact.versioning.ComparableVersion;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Model;
import org.apache.maven.model.io.xpp3.MavenXpp3Writer;
import org.apache.maven.project.DefaultDependencyResolutionRequest;
import org.apache.maven.project.DefaultProjectBuildingRequest;
import org.apache.maven.project.DependencyResolutionException;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.apache.maven.project.ProjectBuildingException;
import org.apache.maven.project.ProjectBuildingRequest;
import org.apache.maven.project.ProjectBuildingResult;
import org.apache.maven.project.ProjectDependenciesResolver;
import org.eclipse.aether.DefaultRepositoryCache;
import org.eclipse.aether.DefaultRepositorySystemSession;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.graph.DependencyNode;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.repository.WorkspaceReader;
import org.eclipse.aether.repository.WorkspaceRepository;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.transfer.ArtifactNotFoundException;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// the libraries that the poms of today use and the ones of the baseline branch didn't. maven reads the old poms too,
// because most libraries come along with another one, and their versions from a parent or a bom
final class LibraryUpdates implements Libraries {

    private static final String POM = "pom.xml";
    private static final String OLD_POMS = "hygiene-old-poms";
    private static final String NO_SHARED_POMS = "maven.defaultProjectBuilder.disableGlobalModelCache";

    private final MavenSession session;
    private final ProjectBuilder projects;
    private final ProjectDependenciesResolver dependencies;
    private final RepositorySystem repositories;

    LibraryUpdates(MavenSession session, ProjectBuilder projects, ProjectDependenciesResolver dependencies,
                   RepositorySystem repositories) {
        this.session = session;
        this.projects = projects;
        this.dependencies = dependencies;
        this.repositories = repositories;
    }

    @Override
    public Updates updates(ValidationContext context) {
        MavenProject root = context.getProject();
        String branch = context.getConfiguration().getBaselineBranch();
        Optional<ChangesSince> changes = ChangesSince.read(root.getBasedir(), branch);
        if (changes.isEmpty()) {
            return new Updates(List.of(), List.of("git could not compare with '" + branch
                    + "' (is the branch fetched? CI checkouts are often shallow)"));
        }
        Map<String, String> incomplete = new LinkedHashMap<>();
        try {
            Set<Path> poms = poms(session.getAllProjects());
            if (Stream.concat(changes.get().before().stream(), changes.get().now().stream())
                    .map(changes.get().root()::resolve).noneMatch(poms::contains)) {
                return new Updates(List.of(), List.of());
            }
            return new Updates(compare(changes.get(), root, poms, incomplete), problems(incomplete));
        } catch (IOException | ProjectBuildingException e) {
            return new Updates(List.of(), List.of("the poms of '" + branch + "' could not be read: " + message(e)));
        }
    }

    // one repository that doesn't answer would be a problem in each module
    private static List<String> problems(Map<String, String> incomplete) {
        if (incomplete.isEmpty()) return List.of();
        Map.Entry<String, String> first = incomplete.entrySet().iterator().next();
        int others = incomplete.size() - 1;
        return List.of("the ones of " + first.getKey() + (others == 0 ? "" : " and " + others + " more")
                + " are not complete: " + first.getValue());
    }

    private static String message(Exception e) {
        return String.valueOf(e.getMessage()).replaceAll("\\s+", " ");
    }

    // git knows the real path. a plugin can give a project another pom during the build
    private static Set<Path> poms(Collection<MavenProject> modules) throws IOException {
        Set<Path> poms = new LinkedHashSet<>();
        for (MavenProject module : modules) {
            for (MavenProject pom = module; pom != null && pom.getFile() != null; pom = pom.getParent()) {
                Path directory = pom.getBasedir().toPath().toRealPath();
                poms.add(directory.resolve(pom.getFile().getName()));
                poms.add(directory.resolve(POM));
            }
        }
        return poms;
    }

    private List<Update> compare(ChangesSince changes, MavenProject root, Set<Path> poms, Map<String, String> incomplete)
            throws IOException, ProjectBuildingException {
        Path directory = Path.of(root.getBuild().getDirectory()).resolve(OLD_POMS);
        CompareMojo.delete(directory);
        try {
            if (!changes.writeOldFilesNamed(poms.stream().map(pom -> pom.getFileName().toString()).collect(Collectors.toSet()),
                    directory.resolve("git"))) {
                throw new IOException("git didn't give them");
            }
            DefaultRepositorySystemSession before = new DefaultRepositorySystemSession(session.getRepositorySession());
            // maven would mix the old modules with the new ones, which have the same names and versions
            before.setCache(new DefaultRepositoryCache());
            OldPoms workspace = new OldPoms(directory);
            before.setWorkspaceReader(workspace);
            List<MavenProject> old =
                    oldModules(directory.resolve("git").resolve(changes.root().relativize(root.getBasedir().toPath().toRealPath())),
                            root.getFile().getName(), before);
            for (MavenProject module : old) {
                workspace.add(module);
            }

            Set<String> modules = Stream.concat(old.stream(), session.getAllProjects().stream())
                    .map(module -> module.getGroupId() + ":" + module.getArtifactId()).collect(Collectors.toSet());
            return updates(libraries(old, before, modules, incomplete),
                    libraries(session.getAllProjects(), session.getRepositorySession(), modules, incomplete));
        } finally {
            CompareMojo.delete(directory);
        }
    }

    // empty when the project is new
    private List<MavenProject> oldModules(Path directory, String name, RepositorySystemSession before)
            throws ProjectBuildingException {
        Optional<Path> root = Stream.of(name, POM).map(directory::resolve).filter(Files::isRegularFile).findFirst();
        if (root.isEmpty()) return List.of();

        ProjectBuildingRequest request = new DefaultProjectBuildingRequest(session.getProjectBuildingRequest());
        request.setRepositorySession(before);
        request.setProject(null);
        request.setProcessPlugins(false);
        request.setResolveDependencies(false);
        // maven 4 keeps each bom by its name, version and repositories, and would give the new one again.
        // one more repository makes a difference, even if nothing is in it
        List<ArtifactRepository> repositories = new ArrayList<>(request.getRemoteRepositories());
        repositories.add(new MavenArtifactRepository(OLD_POMS, directory.toUri().toString(), new DefaultRepositoryLayout(),
                new ArtifactRepositoryPolicy(), new ArtifactRepositoryPolicy()));
        request.setRemoteRepositories(repositories);
        // maven 3.6 keeps each pom by its name and version only
        String setting = System.setProperty(NO_SHARED_POMS, "true");
        try {
            return projects.build(List.of(root.get().toFile()), true, request).stream()
                    .map(ProjectBuildingResult::getProject).toList();
        } finally {
            if (setting == null) {
                System.clearProperty(NO_SHARED_POMS);
            } else {
                System.setProperty(NO_SHARED_POMS, setting);
            }
        }
    }

    // by name and then by version
    private Map<String, Map<String, Library>> libraries(Collection<MavenProject> modules, RepositorySystemSession session,
                                                        Set<String> notLibraries, Map<String, String> incomplete) {
        Map<String, Map<String, Library>> found = new TreeMap<>();
        for (MavenProject module : modules) {
            for (DependencyNode direct : directLibraries(module, session, incomplete)) {
                Dependency dependency = dependency(module, direct);
                for (Artifact artifact : withAllBelow(direct)) {
                    String name = artifact.getGroupId() + ":" + artifact.getArtifactId();
                    if (notLibraries.contains(name) || !artifact.getExtension().equals("jar")) continue;
                    if (!artifact.getClassifier().isEmpty()) name += ":" + artifact.getClassifier();
                    Library library = new Library(name, artifact.getBaseVersion(), module, dependency);
                    found.computeIfAbsent(name, key -> new LinkedHashMap<>()).merge(library.version(), library,
                            (one, other) -> one.isDirect() || !other.isDirect() ? one : other);
                }
            }
        }
        return found;
    }

    private List<DependencyNode> directLibraries(MavenProject module, RepositorySystemSession session,
                                                 Map<String, String> incomplete) {
        DefaultDependencyResolutionRequest request = new DefaultDependencyResolutionRequest(module, session);
        // only the names and versions, no jars
        request.setResolutionFilter((node, parents) -> false);
        DependencyNode graph;
        try {
            graph = dependencies.resolve(request).getDependencyGraph();
        } catch (DependencyResolutionException e) {
            incomplete.putIfAbsent(module.getArtifactId() + " " + module.getVersion(), message(e));
            graph = e.getResult().getDependencyGraph();
        }
        return graph == null ? List.of() : graph.getChildren();
    }

    // a library that moved is in the pom with its old name
    private static Dependency dependency(MavenProject module, DependencyNode direct) {
        Artifact artifact = direct.getRelocations().isEmpty() ? direct.getArtifact() : direct.getRelocations().get(0);
        return module.getDependencies().stream()
                .filter(dependency -> dependency.getGroupId().equals(artifact.getGroupId())
                        && dependency.getArtifactId().equals(artifact.getArtifactId()))
                .findFirst().orElseGet(() -> {
                    Dependency unknown = new Dependency();
                    unknown.setGroupId(artifact.getGroupId());
                    unknown.setArtifactId(artifact.getArtifactId());
                    return unknown;
                });
    }

    private static List<Artifact> withAllBelow(DependencyNode node) {
        List<Artifact> found = new ArrayList<>();
        Set<DependencyNode> seen = new HashSet<>();
        Deque<DependencyNode> open = new ArrayDeque<>(List.of(node));
        while (!open.isEmpty()) {
            DependencyNode next = open.poll();
            // one with the scope system is a file on this computer
            if (!seen.add(next) || "system".equals(next.getDependency().getScope())) continue;
            found.add(next.getArtifact());
            open.addAll(next.getChildren());
        }
        return found;
    }

    private static List<Update> updates(Map<String, Map<String, Library>> before, Map<String, Map<String, Library>> now) {
        List<Update> updates = new ArrayList<>();
        now.forEach((name, versions) -> {
            Map<String, Library> old = before.getOrDefault(name, Map.of());
            Library newest = old.values().stream()
                    .max(Comparator.comparing(library -> new ComparableVersion(library.version()))).orElse(null);
            versions.forEach((version, library) -> {
                if (!old.containsKey(version)) updates.add(new Update(library, newest));
            });
        });
        return updates;
    }

    @Override
    public Map<Library, Jars> download(Collection<Library> libraries) {
        Map<Library, ArtifactRequest> jars = new LinkedHashMap<>();
        Map<Library, ArtifactRequest> sources = new LinkedHashMap<>();
        for (Library library : libraries) {
            String[] name = library.name().split(":");
            String classifier = name.length > 2 ? name[2] : "";
            jars.put(library, request(library, name, classifier));
            sources.put(library, request(library, name, classifier.equals("tests") ? "test-sources" : "sources"));
        }
        Map<ArtifactRequest, ArtifactResult> results = resolve(Stream.concat(
                jars.values().stream(), sources.values().stream()).toList());

        Map<Library, Jars> found = new LinkedHashMap<>();
        jars.forEach((library, request) -> found.put(library,
                jars(results.get(request), results.get(sources.get(library)))));
        return found;
    }

    private static ArtifactRequest request(Library library, String[] name, String classifier) {
        // the folder with the old poms is deleted by now, and maven 3.6 would create it again
        List<RemoteRepository> repositories = library.module().getRemoteProjectRepositories().stream()
                .filter(repository -> !repository.getId().equals(OLD_POMS)).toList();
        return new ArtifactRequest(new DefaultArtifact(name[0], name[1], classifier, "jar", library.version()),
                repositories, null);
    }

    // all at once, so that maven downloads several at the same time
    private Map<ArtifactRequest, ArtifactResult> resolve(List<ArtifactRequest> requests) {
        List<ArtifactResult> results;
        try {
            results = repositories.resolveArtifacts(session.getRepositorySession(), requests);
        } catch (ArtifactResolutionException e) {
            results = e.getResults();
        }
        return results.stream().collect(Collectors.toMap(ArtifactResult::getRequest, result -> result));
    }

    private Jars jars(ArtifactResult jar, ArtifactResult sources) {
        if (!jar.isResolved()) return new Jars(null, null, problem(jar));
        File file = jar.getArtifact().getFile();
        if (sources.isResolved()) return new Jars(file, sources.getArtifact().getFile(), null);
        // offline, maven says "not found" about everything
        boolean missing = !session.isOffline()
                && sources.getExceptions().stream().allMatch(ArtifactNotFoundException.class::isInstance);
        return new Jars(file, null, missing ? null : problem(sources));
    }

    private String problem(ArtifactResult result) {
        if (session.isOffline()) return "Maven is offline, and the jars are not in the local repository";
        return result.getExceptions().stream().map(Exception::getMessage).findFirst().orElse("The download failed");
    }

    // gives maven the old poms when a module uses another one. they are complete, without a parent and a bom,
    // because maven 4 would look for those among the new ones
    private static final class OldPoms implements WorkspaceReader {

        private final WorkspaceRepository repository = new WorkspaceRepository("old");
        private final Map<String, File> poms = new HashMap<>();
        private final Path directory;

        OldPoms(Path directory) {
            this.directory = directory;
        }

        void add(MavenProject module) throws IOException {
            Model model = module.getModel().clone();
            model.setGroupId(module.getGroupId());
            model.setVersion(module.getVersion());
            model.setParent(null);
            model.setBuild(null);
            model.setReporting(null);
            model.setProfiles(null);
            Path pom = Files.createDirectories(directory.resolve("complete")).resolve(poms.size() + ".xml");
            try (OutputStream out = Files.newOutputStream(pom)) {
                new MavenXpp3Writer().write(out, model);
            }
            poms.put(module.getGroupId() + ":" + module.getArtifactId() + ":" + module.getVersion(), pom.toFile());
        }

        @Override
        public WorkspaceRepository getRepository() {
            return repository;
        }

        @Override
        public File findArtifact(Artifact artifact) {
            return artifact.getExtension().equals("pom")
                    ? poms.get(artifact.getGroupId() + ":" + artifact.getArtifactId() + ":" + artifact.getBaseVersion()) : null;
        }

        @Override
        public List<String> findVersions(Artifact artifact) {
            return List.of();
        }
    }
}
