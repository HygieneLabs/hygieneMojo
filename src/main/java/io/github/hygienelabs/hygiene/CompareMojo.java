package io.github.hygienelabs.hygiene;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.Waiver;
import io.github.hygienelabs.hygiene.report.ComparisonReport;
import io.github.hygienelabs.hygiene.validator.ChangesSince;
import io.github.hygienelabs.hygiene.validator.CodeComparison;
import io.github.hygienelabs.hygiene.validator.CodeComparison.ChangedClass;
import io.github.hygienelabs.hygiene.validator.CodeComparison.Kind;
import io.github.hygienelabs.hygiene.validator.CodeComparison.Module;
import io.github.hygienelabs.hygiene.validator.CodeComparison.Source;
import io.github.hygienelabs.hygiene.validator.ValidatorFileUtils;
import org.apache.maven.artifact.DependencyResolutionRequiredException;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.lifecycle.LifecycleExecutor;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystem;

import javax.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Tells whether the changes since a branch leave the compiled code the same. Runs once for all modules and needs
 * their classes, so it goes together with {@code compile}: {@code mvn compile hygiene:compare}.
 */
@Mojo(name = "compare", aggregator = true, threadSafe = true, requiresDependencyResolution = ResolutionScope.COMPILE)
public final class CompareMojo extends AbstractMojo {

    static final String RULE_ID = "HM-SCM-002";

    private static final Pattern NO_CODE_COMMIT = Pattern.compile("(docs|style)(\\([^)]*\\))?!?:.*",
            Pattern.CASE_INSENSITIVE);
    private static final int SHOWN = 10;

    /**
     * The Maven session.
     */
    @Parameter(defaultValue = "${session}", readonly = true, required = true)
    private MavenSession session;

    /**
     * The Maven project being built.
     */
    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    /**
     * Skip the comparison.
     */
    @Parameter(property = "hygiene.skip", defaultValue = "false")
    private boolean skip;

    /**
     * Branch to compare the compiled code with.
     */
    @Parameter(property = "hygiene.baselineBranch", defaultValue = "main")
    private String baselineBranch;

    /**
     * Rule IDs to turn off.
     */
    @Parameter(property = "hygiene.disabledRules")
    private List<String> disabledRules = new ArrayList<>();

    /**
     * File with accepted findings, see Waivers.
     */
    @Parameter(property = "hygiene.waiverFile", defaultValue = HygieneMojo.DEFAULT_WAIVER_FILE)
    private String waiverFile;

    /**
     * Also fail on WARNING findings.
     */
    @Parameter(property = "hygiene.failOnWarning", defaultValue = "false")
    private boolean failOnWarning;

    @Inject
    private LifecycleExecutor lifecycle;

    @Inject
    private RepositorySystem repositories;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        if (skip) {
            getLog().info("HygieneMojo: skipping (hygiene.skip=true)");
            return;
        }
        List<Waiver> waivers = readWaivers();
        Optional<ChangesSince> changes = ChangesSince.read(project.getBasedir(), baselineBranch);
        if (changes.isEmpty()) {
            getLog().warn("HygieneMojo: can't tell what changed, because git has no commit that this branch shares with "
                    + baselineBranch + ". A clone in CI needs the whole history, and hygiene.baselineBranch the right name");
            return;
        }
        try {
            compare(changes.get(), waivers);
        } catch (IOException | UncheckedIOException e) {
            throw new MojoExecutionException("HygieneMojo: could not compare the compiled code: " + e.getMessage(), e);
        }
    }

    private List<Waiver> readWaivers() throws MojoExecutionException {
        try {
            return HygieneMojo.readWaivers(waiverFile, project.getBasedir());
        } catch (IllegalArgumentException e) {
            throw new MojoExecutionException("HygieneMojo: invalid configuration: " + e.getMessage(), e);
        }
    }

    private void compare(ChangesSince changes, List<Waiver> waivers) throws IOException, MojoFailureException {
        Path build = Path.of(project.getBuild().getDirectory());
        // stays there, so that both versions of a class can be looked at
        Path directory = build.resolve("hygiene-compare");
        delete(directory);
        CodeComparison comparison = new CodeComparison(directory);

        Path oldFiles = directory.resolve("old-files");
        SortedSet<String> notCompared = new TreeSet<>(changes.before());
        notCompared.addAll(changes.now());
        Map<MavenProject, List<Source>> before = new LinkedHashMap<>();
        for (MavenProject module : session.getProjects()) {
            before.put(module, sources(module, changes.before(), changes.root(), oldFiles));
        }
        List<String> old = before.values().stream().flatMap(List::stream).map(Source::path).toList();
        boolean hasOldFiles = changes.writeOldVersions(old, oldFiles);

        for (MavenProject module : session.getProjects()) {
            List<Source> now = sources(module, changes.now(), changes.root(), changes.root());
            if (before.get(module).isEmpty() && now.isEmpty()) continue;
            compare(module, before.get(module), now, hasOldFiles, comparison);
            Stream.concat(before.get(module).stream(), now.stream()).map(Source::path).forEach(notCompared::remove);
        }

        print(comparison, notCompared);
        Path report = build.resolve(ComparisonReport.FILE_NAME);
        ComparisonReport.write(report, baselineBranch, changes.commit(), comparison, notCompared);
        if (comparison.files() > 0) getLog().info("HygieneMojo: report written to " + report);
        checkCommits(changes, comparison, waivers);
    }

    private void compare(MavenProject module, List<Source> before, List<Source> now, boolean hasOldFiles,
                         CodeComparison comparison)
            throws IOException {
        Path classes = Path.of(module.getBuild().getOutputDirectory());
        // the classpath of other modules has the folder or the jar, that depends on how far the build got
        List<Path> outputs = Stream.concat(Stream.of(classes),
                Stream.ofNullable(module.getArtifact()).map(artifact -> artifact.getFile()).filter(Objects::nonNull)
                        .map(File::toPath))
                .toList();
        String name = module.getGroupId() + "." + module.getArtifactId();
        List<String> options = List.of();
        List<Path> classpath = List.of();
        String problem = hasOldFiles ? null : "git didn't give the old versions";
        try {
            Optional<CompilerSettings> settings = CompilerSettings.of(lifecycle, session, module);
            if (settings.isPresent()) {
                options = settings.get().options(settings.get().processorPath(repositories, session, module));
                classpath = classpath(module, classes);
            } else {
                problem = "the maven-compiler-plugin doesn't compile this project";
            }
        } catch (Exception e) {
            getLog().debug(e);
            problem = "can't read the settings of the compiler: " + e.getMessage();
        }
        Module compared = new Module(name, before, now, classes, outputs, classpath, options);
        if (problem == null) {
            comparison.compare(compared);
        } else {
            comparison.unknown(compared, problem);
        }
    }

    private static List<Path> classpath(MavenProject module, Path classes) throws DependencyResolutionRequiredException {
        return module.getCompileClasspathElements().stream().map(Path::of).filter(entry -> !entry.equals(classes)).toList();
    }

    // the java files of the module among the changed ones. a module-info only compiles together with everything else
    private static List<Source> sources(MavenProject module, Collection<String> paths, Path root, Path versions)
            throws IOException {
        Path basedir = module.getBasedir().toPath();
        List<Source> sources = new ArrayList<>();
        for (String folder : module.getCompileSourceRoots()) {
            // git knows the real path, and the folder itself can be gone
            Path sourceRoot = basedir.toRealPath().resolve(basedir.relativize(Path.of(folder)));
            for (String path : paths) {
                Path file = root.resolve(path);
                if (path.endsWith(".java") && !path.endsWith("module-info.java") && file.startsWith(sourceRoot)) {
                    String packagePath = sourceRoot.relativize(file).toString().replace(File.separatorChar, '/');
                    sources.add(new Source(path, packagePath, versions.resolve(path)));
                }
            }
        }
        return sources;
    }

    private void print(CodeComparison comparison, SortedSet<String> notCompared) {
        if (comparison.files() == 0) {
            getLog().info("HygieneMojo: no Java file of the project changed since " + baselineBranch);
        } else {
            getLog().info("HygieneMojo: compared " + count(comparison.files(), "Java file") + " with " + baselineBranch
                    + ", " + count(comparison.classes(), "class"));
            printChanges(comparison);
            printUnknown(comparison);
        }
        if (!notCompared.isEmpty()) {
            // what can change the program comes first
            List<String> files = notCompared.stream().sorted(Comparator.comparing(
                    path -> !path.endsWith("pom.xml") && !path.contains("src/main/"))).toList();
            getLog().info("Not compared, because only the Java files of the program are: " + shorten(files));
        }
    }

    private void printChanges(CodeComparison comparison) {
        List<ChangedClass> changed = comparison.changed();
        if (comparison.isSame() && changed.isEmpty()) {
            getLog().info("The compiled code is the same");
            return;
        }
        if (changed.isEmpty()) return;
        getLog().info(changed.size() < comparison.classes() && comparison.unknown().isEmpty()
                ? "The compiled code is the same, except for:" : "The compiled code is not the same:");
        changed.forEach(change -> getLog().info("  " + change.name() + describe(change)));
    }

    private static String describe(ChangedClass change) {
        return switch (change.kind()) {
            case NEW -> " (new)";
            case REMOVED -> " (removed)";
            case ORDER -> " (only the order of its fields and methods)";
            case CHANGED -> change.members().isEmpty() ? "" : ": " + shorten(change.members().stream()
                    .map(member -> member.equals("<init>") ? "constructor" : member)
                    .map(member -> member.equals("<clinit>") ? "static initializer" : member).toList());
        };
    }

    private void printUnknown(CodeComparison comparison) {
        Map<String, List<String>> reasons = comparison.unknown().entrySet().stream().collect(Collectors.groupingBy(
                Map.Entry::getValue, LinkedHashMap::new, Collectors.mapping(Map.Entry::getKey, Collectors.toList())));
        reasons.forEach((reason, files) -> getLog().warn("Can't tell for " + shorten(files) + ": " + reason));
    }

    private void checkCommits(ChangesSince changes, CodeComparison comparison, List<Waiver> waivers)
            throws IOException, MojoFailureException {
        if (disabledRules.stream().anyMatch(rule -> rule.strip().equalsIgnoreCase(RULE_ID))) return;
        // the order alone is what a cleanup of the style does
        Map<String, List<String>> files = comparison.changed().stream().filter(change -> change.kind() != Kind.ORDER)
                .collect(Collectors.groupingBy(ChangedClass::file, LinkedHashMap::new,
                        Collectors.mapping(ChangedClass::name, Collectors.toList())));
        List<String> subjects = changes.commitSubjects().orElse(List.of());
        if (files.isEmpty() || subjects.isEmpty() || !changes.areCommitted(files.keySet())
                || !subjects.stream().allMatch(subject -> NO_CODE_COMMIT.matcher(subject.strip()).matches())) return;

        // git knows the real path
        File root = project.getBasedir().toPath().toRealPath().toFile();
        List<Finding> findings = files.entrySet().stream().map(entry -> Finding.of(Severity.WARNING,
                getClass().getSimpleName(), "Every commit since " + baselineBranch + " is docs or style, but the"
                        + " compiled code of " + shorten(entry.getValue()) + " changed",
                RULE_ID,
                FindingLocation.file(ValidatorFileUtils.relativePath(
                        root, changes.root().resolve(entry.getKey()).toFile()))))
                .toList();
        findings = Waiver.apply(waivers, findings, LocalDate.now(ZoneOffset.UTC),
                finding -> finding.location().filePath(), getLog()::info);
        findings.forEach(finding -> getLog().warn(finding.toLogLine()));
        if (failOnWarning && !findings.isEmpty()) {
            throw new MojoFailureException("HygieneMojo: build failed, because commits that are only docs or style"
                    + " changed the compiled code (failOnWarning=true). Give the commit the right type, for example fix");
        }
    }

    private static String count(int number, String thing) {
        return number + " " + thing + (number == 1 ? "" : thing.endsWith("s") ? "es" : "s");
    }

    private static String shorten(List<String> all) {
        String shown = String.join(", ", all.subList(0, Math.min(SHOWN, all.size())));
        return all.size() > SHOWN ? shown + " and " + (all.size() - SHOWN) + " more" : shown;
    }

    static void delete(Path directory) throws IOException {
        if (!Files.exists(directory)) return;
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        }
    }
}
