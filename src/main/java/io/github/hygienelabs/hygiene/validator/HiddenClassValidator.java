package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import org.apache.maven.model.Dependency;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reports classes in a new version of a library that its source jar doesn't have. Maven Central wants a source jar
 * for every library, but nobody checks that it belongs to the jar.
 */
public final class HiddenClassValidator implements HygieneValidator {

    static final String RULE_ID = "HM-DEP-006";

    private static final int SHOWN = 5;
    private static final int MAX_LENGTH = 300;

    /**
     * A library in the version that one of the modules uses.
     *
     * @param name group:artifact, and :classifier when it has one
     * @param version the version
     * @param module the module that uses it
     * @param dependency the one in the pom of the module that brings it in
     */
    public record Library(String name, String version, MavenProject module, Dependency dependency) {

        /** Whether the pom names the library itself. */
        public boolean isDirect() {
            return (name + ":").startsWith(through() + ":");
        }

        private String through() {
            return dependency.getGroupId() + ":" + dependency.getArtifactId();
        }

        @Override
        public String toString() {
            return name + " " + version + (isDirect() ? "" : " (through " + through() + ")");
        }
    }

    /**
     * A library that is new, or has another version than before.
     *
     * @param now what the project uses now
     * @param before what it used on the branch, null when it didn't
     */
    public record Update(Library now, Library before) {}

    /**
     * What changed since the branch.
     *
     * @param list the libraries
     * @param problems why the list can be incomplete
     */
    public record Updates(List<Update> list, List<String> problems) {}

    /**
     * The files of a library.
     *
     * @param jar the library
     * @param sources its source jar, null when there is none
     * @param problem why they aren't here, null when they are
     */
    public record Jars(File jar, File sources, String problem) {}

    /** What only Maven knows. */
    public interface Libraries {

        Updates updates(ValidationContext context);

        Map<Library, Jars> download(Collection<Library> libraries);
    }

    private final Libraries libraries;

    public HiddenClassValidator(Libraries libraries) {
        this.libraries = libraries;
    }

    // a library that several modules use has to be read only once
    @Override
    public ValidationScope scope() {
        return ValidationScope.ROOT_ONLY;
    }

    @Override
    public List<Finding> validate(ValidationContext context) {
        if (!context.getConfiguration().isCheckHiddenClasses()) return List.of();

        Updates updates = libraries.updates(context);
        List<Finding> findings = new ArrayList<>(updates.problems().stream()
                .map(problem -> info("Libraries were not checked for classes without source: " + clean(problem))).toList());

        Map<Library, String> problems = new LinkedHashMap<>();
        Map<Library, ClassesWithoutSource> now = read(updates.list().stream().map(Update::now).toList(), problems);
        List<Update> incomplete = updates.list().stream()
                .filter(update -> now.containsKey(update.now()) && !now.get(update.now()).paths().isEmpty()).toList();
        // only these need the old version
        Map<Library, ClassesWithoutSource> before = read(
                incomplete.stream().map(Update::before).filter(Objects::nonNull).distinct().toList(), problems);

        for (Update update : incomplete) {
            compare(update, now.get(update.now()), before.get(update.before())).ifPresent(message -> findings.add(
                    Finding.of(update.before() == null ? Severity.INFO : Severity.WARNING, getClass().getSimpleName(),
                            message, RULE_ID, PomLocations.of(context, update.now().module(), update.now().dependency(), "version"))));
        }
        if (!problems.isEmpty()) {
            findings.add(
                    info("Not checked for classes without source: " + shorten(problems.keySet().stream().map(Library::toString).toList())
                            + ". " + clean(problems.values().iterator().next())));
        }
        return List.copyOf(findings);
    }

    private Map<Library, ClassesWithoutSource> read(Collection<Library> wanted, Map<Library, String> problems) {
        Map<Library, ClassesWithoutSource> found = new HashMap<>();
        if (wanted.isEmpty()) return found;
        libraries.download(wanted).forEach((library, jars) -> {
            if (jars.problem() != null) {
                problems.put(library, jars.problem());
                return;
            }
            try {
                found.put(library, ClassesWithoutSource.read(jars.jar(), jars.sources()));
            } catch (IOException e) {
                problems.put(library, "The jar could not be read: " + e.getMessage());
            }
        });
        return found;
    }

    private static Optional<String> compare(Update update, ClassesWithoutSource now, ClassesWithoutSource before) {
        if (update.before() == null) {
            return Optional.of(update.now() + " is new in this project and has " + (now.isEverything()
                    ? "no source for its classes" : count(now.paths()) + " without source: " + shorten(now.paths())));
        }
        // a library that never has source would be reported with each update
        if (before == null || before.isEverything()) return Optional.empty();

        // a copy of another library often has its version in the name of the package
        Set<String> known = before.paths().stream().map(HiddenClassValidator::withoutNumbers).collect(Collectors.toSet());
        List<String> added = now.paths().stream().filter(path -> !known.contains(withoutNumbers(path))).toList();
        if (added.isEmpty()) return Optional.empty();
        String old = update.before().version();
        return Optional.of(update.now() + " has " + (now.isEverything() ? "no source for its classes, " + old + " had it"
                : count(added) + " without source that " + old + " didn't have: " + shorten(added)));
    }

    private static String count(Collection<String> paths) {
        return paths.size() + (paths.size() == 1 ? " class" : " classes");
    }

    private static String withoutNumbers(String path) {
        return path.replaceAll("\\d+", "#");
    }

    private static String shorten(Collection<String> all) {
        String shown = all.stream().limit(SHOWN).map(HiddenClassValidator::clean).collect(Collectors.joining(", "));
        return all.size() > SHOWN ? shown + " and " + (all.size() - SHOWN) + " more" : shown;
    }

    // the names come from a jar that nobody has looked at yet, so they could contain a new line for the log.
    // the address of a repository can have a password
    private static String clean(String text) {
        return Texts.truncate(text.replaceAll("\\p{C}+", "?").replaceAll("://[^/@\\s]+@", "://"), MAX_LENGTH);
    }

    private Finding info(String message) {
        return Finding.of(Severity.INFO, getClass().getSimpleName(), message, RULE_ID);
    }
}
