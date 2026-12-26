package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import io.github.hygienelabs.hygiene.validator.JarContents.Library;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

// an SBOM is made from the list of dependencies. this looks into the finished jar and compares
public final class SbomContentValidator implements HygieneValidator {

    static final String MISMATCH = "HM-GOV-007";

    private static final Set<String> WITHOUT_CLASSES = Set.of("sources", "javadoc", "tests", "test-sources");
    private static final Pattern SNAPSHOT_TIMESTAMP = Pattern.compile("-\\d{8}\\.\\d{6}-\\d+$");

    @Override
    public List<Finding> validate(ValidationContext context) {
        if (!context.getConfiguration().isValidateSbom()) return List.of();

        // no SBOM at all is HM-GOV-004
        List<String> sboms = SbomExistenceValidator.present(context.getProjectRoot());
        if (sboms.isEmpty()) return List.of();

        List<Finding> findings = new ArrayList<>();
        for (File jar : finishedJars(context)) {
            findings.addAll(check(context, jar, sboms));
        }
        return List.copyOf(findings);
    }

    private List<Finding> check(ValidationContext context, File jar, List<String> sboms) {
        Map<String, Library> libraries;
        try {
            libraries = libraries(context.getProject(), jar);
        } catch (IOException e) {
            return List.of(notCompared(jar, "the file could not be read (" + e.getMessage() + ")"));
        }
        if (libraries.isEmpty()) return List.of();

        List<Finding> findings = new ArrayList<>();
        boolean compared = false;
        for (String path : sboms) {
            Optional<SbomComponents> sbom = read(new File(context.getProjectRoot(), path));
            if (sbom.isEmpty()) continue;
            compared = true;
            for (Library library : libraries.values()) {
                compare(jar, library, path, sbom.get()).ifPresent(findings::add);
            }
        }
        return compared ? findings : List.of(notCompared(jar,
                "that needs a readable one in the JSON format of CycloneDX, found " + String.join(", ", sboms)));
    }

    private Optional<Finding> compare(File jar, Library library, String path, SbomComponents sbom) {
        Set<String> listed = sbom.versions(library.name());
        String found = jar.getName() + " contains " + library.name()
                + (library.version() == null ? "" : " " + library.version())
                + (library.inside() == null ? "" : " (inside " + library.inside() + ")");

        if (listed.isEmpty()) {
            return Optional.of(finding(Severity.WARNING, found + ", but " + path + " doesn't list it"));
        }
        boolean same = library.version() == null || listed.contains("")
                || listed.stream().anyMatch(version -> snapshot(version).equals(snapshot(library.version())));
        return same ? Optional.empty() : Optional.of(finding(Severity.WARNING,
                found + ", but " + path + " lists " + String.join(", ", listed)));
    }

    // each library and version once, the first place is enough to find it
    private static Map<String, Library> libraries(MavenProject project, File jar) throws IOException {
        String own = project.getGroupId() + ":" + project.getArtifactId();
        Map<String, Library> libraries = new TreeMap<>();
        for (Library library : JarContents.libraries(jar)) {
            if (!library.name().equals(own)) libraries.putIfAbsent(library.name() + ":" + library.version(), library);
        }
        return libraries;
    }

    private static Set<File> finishedJars(ValidationContext context) {
        MavenProject project = context.getProject();
        Set<File> jars = new LinkedHashSet<>();
        if (project.getArtifact() != null) addJar(jars, project.getArtifact().getFile());
        for (Artifact attached : project.getAttachedArtifacts()) {
            if (attached.getClassifier() == null || !WITHOUT_CLASSES.contains(attached.getClassifier())) {
                addJar(jars, attached.getFile());
            }
        }
        if (jars.isEmpty()) {
            // the goal was started alone, after a build. then maven doesn't know the jar
            String name = project.getBuild().getFinalName();
            if (name == null) name = project.getArtifactId() + "-" + project.getVersion();
            for (String extension : List.of(".jar", ".war", ".ear")) {
                addJar(jars, new File(context.getProjectRoot(), "target/" + name + extension));
            }
        }
        return jars;
    }

    private static void addJar(Set<File> jars, File file) {
        if (file != null && file.isFile() && file.getName().matches(".*\\.[jwe]ar")) jars.add(file);
    }

    // a broken one is HM-GOV-005
    private static Optional<SbomComponents> read(File sbom) {
        if (!sbom.getName().endsWith(".json")) return Optional.empty();
        try {
            return SbomComponents.read(Files.readString(sbom.toPath()));
        } catch (IOException | IllegalStateException e) {
            return Optional.empty();
        }
    }

    // the jar says 1.0-SNAPSHOT where another tool writes 1.0-20261226.101112-3
    private static String snapshot(String version) {
        return SNAPSHOT_TIMESTAMP.matcher(version).replaceFirst("-SNAPSHOT");
    }

    private Finding notCompared(File jar, String reason) {
        return finding(Severity.INFO, "The libraries in " + jar.getName() + " were not compared with the SBOM: " + reason);
    }

    // no location, like the other findings about build output
    private Finding finding(Severity severity, String message) {
        return Finding.of(severity, getClass().getSimpleName(), message, MISMATCH);
    }
}
