package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import io.github.hygienelabs.hygiene.validator.NewHelpers.Helper;
import org.apache.maven.model.Dependency;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

// new code often brings its own isBlank although the project already has a library with one
public final class ExistingHelperValidator implements HygieneValidator {

    static final String EXISTS = "HM-SRC-006";

    private static final String SPRING_CORE = "org.springframework:spring-core";
    private static final Set<String> LIBRARIES = Set.of(
            "org.apache.commons:commons-lang3", "commons-io:commons-io", "commons-codec:commons-codec",
            "org.apache.commons:commons-collections4", "com.google.guava:guava", SPRING_CORE);
    // each of their libraries brings spring-core, and hardly anybody names it in the pom
    private static final Set<String> SPRING = Set.of("org.springframework", "org.springframework.boot");

    @Override
    public List<Finding> validate(ValidationContext context) {
        HygieneConfiguration cfg = context.getConfiguration();
        if (!cfg.isCheckExistingHelpers()) return List.of();

        List<Dependency> libraries = libraries(context.getProject());
        if (libraries.isEmpty()) return List.of();

        Optional<GitDiff.Changes> changes = GitDiff.shared(context);
        if (changes.isEmpty()) {
            return List.of(notCompared("git could not compare with '" + cfg.getBaselineBranch()
                    + "' (is the branch fetched? CI checkouts are often shallow)"));
        }
        Map<Path, NewHelpers> files = changedFiles(context.getProject(), changes.get());
        Set<String> names = files.values().stream().flatMap(file -> file.helpers().stream()).map(Helper::name).collect(Collectors.toSet());
        if (names.isEmpty()) return List.of();

        List<Finding> findings = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        Map<String, LibraryHelpers> offered = new LinkedHashMap<>();
        for (Dependency library : libraries) {
            String nameAndVersion = library.getArtifactId() + " " + library.getVersion();
            File jar = jar(context.getLocalRepositoryDir(), library);
            if (!jar.isFile()) {
                missing.add(nameAndVersion);
                continue;
            }
            try {
                offered.put(nameAndVersion, LibraryHelpers.read(jar, names));
            } catch (IOException e) {
                findings.add(notCompared(jar.getName() + " could not be read (" + e.getMessage() + ")"));
            }
        }

        if (!missing.isEmpty()) {
            findings.add(notCompared("not in the local repository yet: " + String.join(", ", missing) + ". Run the check in a later phase"));
        }

        Path root = realPath(context.getProjectRoot().toPath());
        files.forEach((path, file) -> {
            String relative = ValidatorFileUtils.relativePath(root.toFile(), path.toFile());
            for (Helper helper : file.helpers()) {
                if (changes.get().contains(path, helper.line(), helper.lastLine())) {
                    compare(relative, file, helper, offered).ifPresent(findings::add);
                }
            }
        });
        return List.copyOf(findings);
    }

    // one hint is enough, even when several libraries have such a method
    private Optional<Finding> compare(String path, NewHelpers file, Helper helper, Map<String, LibraryHelpers> offered) {
        String hint = null;
        for (Map.Entry<String, LibraryHelpers> library : offered.entrySet()) {
            for (Method method : library.getValue().matching(helper)) {
                Class<?> type = method.getDeclaringClass();
                if (file.calls(type.getName(), method.getName())) return Optional.empty();
                if (hint == null) {
                    hint = library.getKey() + ": " + type.getSimpleName() + "."
                            + NewHelpers.signature(method.getName(), List.of(method.getParameterTypes()));
                }
            }
        }
        return hint == null ? Optional.empty() : Optional.of(Finding.of(Severity.INFO, getClass().getSimpleName(),
                helper.signature() + " at " + path + ":" + helper.line() + " is also in " + hint + ". If it does the same, use that one.",
                EXISTS, FindingLocation.at(path, helper.line())));
    }

    private static List<Dependency> libraries(MavenProject project) {
        List<Dependency> found = new ArrayList<>();
        boolean spring = false;
        for (Dependency dependency : project.getDependencies()) {
            if ("test".equals(dependency.getScope())) continue;
            if (LIBRARIES.contains(name(dependency))) found.add(dependency);
            spring |= SPRING.contains(dependency.getGroupId());
        }
        if (spring && project.getDependencyManagement() != null
                && found.stream().noneMatch(dependency -> name(dependency).equals(SPRING_CORE))) {
            project.getDependencyManagement().getDependencies().stream()
                    .filter(dependency -> name(dependency).equals(SPRING_CORE)).findFirst().ifPresent(found::add);
        }
        return found;
    }

    private static Map<Path, NewHelpers> changedFiles(MavenProject project, GitDiff.Changes changes) {
        List<Path> sources = project.getCompileSourceRoots().stream().map(root -> realPath(Path.of(root))).toList();
        Map<Path, NewHelpers> files = new TreeMap<>();
        for (Path file : changes.files()) {
            if (file.toString().endsWith(".java") && sources.stream().anyMatch(file::startsWith)) {
                files.put(file, new NewHelpers(String.join("\n", ValidatorFileUtils.readLinesSilently(file.toFile()))));
            }
        }
        return files;
    }

    private static String name(Dependency dependency) {
        return dependency.getGroupId() + ":" + dependency.getArtifactId();
    }

    private static File jar(File repository, Dependency library) {
        return new File(repository, library.getGroupId().replace('.', '/') + "/" + library.getArtifactId() + "/" + library.getVersion()
                + "/" + library.getArtifactId() + "-" + library.getVersion() + ".jar");
    }

    // git gives real paths, a project can be reached through a link
    private static Path realPath(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            return path.toAbsolutePath().normalize();
        }
    }

    private Finding notCompared(String reason) {
        return Finding.of(Severity.INFO, getClass().getSimpleName(),
                "New methods were not compared with the libraries of the project: " + reason, EXISTS);
    }
}
