package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import org.apache.maven.model.Dependency;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class SnapshotDependencyValidator implements HygieneValidator {
    private static final String SNAPSHOT_SUFFIX = "-SNAPSHOT";

    /**
     * The suffix of one build of a snapshot: the date, the time and the build number, as in
     * {@code 1.0-20240131.101010-3}.
     */
    private static final Pattern TIMESTAMPED_SNAPSHOT = Pattern.compile("-\\d{8}\\.\\d{6}-\\d+$");

    @Override
    public List<Finding> validate(ValidationContext context) {
        List<Finding> findings = new ArrayList<>();

        for (Dependency dep : context.getProject().getDependencies()) {
            if (isSnapshot(dep.getVersion()) && !DeclaredVersions.isSibling(
                    context, dep.getGroupId(), dep.getArtifactId(), dep.getVersion())) {
                findings.add(finding(Severity.ERROR, "dependency",
                        dep.getGroupId() + ":" + dep.getArtifactId() + ":" + dep.getVersion(),
                        PomLocations.of(context, dep, "version")));
            }
        }
        for (DeclaredVersions.Declared declared : DeclaredVersions.of(context)) {
            if (isSnapshot(declared.version())) {
                findings.add(finding(declared.used() ? Severity.ERROR : Severity.WARNING,
                        declared.kind(), declared.coordinates(), declared.location()));
            }
        }
        return List.copyOf(findings);
    }

    private Finding finding(Severity severity, String kind, String coordinates, FindingLocation location) {
        return Finding.of(severity, getClass().getSimpleName(),
                "SNAPSHOT " + kind + " detected: " + coordinates
                        + " — SNAPSHOT versions produce non-reproducible builds.",
                "HM-DEP-001", location);
    }

    /**
     * A timestamped snapshot, {@code 1.0-20240131.101010-3}, is one particular build of {@code 1.0-SNAPSHOT} and a
     * snapshot too. The date, the time and the build number have to be there, because a version like
     * {@code 2.0.20240131} carries a date without being a snapshot.
     */
    private static boolean isSnapshot(String version) {
        return version != null
                && (version.endsWith(SNAPSHOT_SUFFIX) || TIMESTAMPED_SNAPSHOT.matcher(version).find());
    }
}
