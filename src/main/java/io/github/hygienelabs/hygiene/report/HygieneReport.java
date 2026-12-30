package io.github.hygienelabs.hygiene.report;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.Severity;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * The result of one run.
 *
 * @param projectGroupId the groupId of the project
 * @param projectArtifactId the artifactId of the project
 * @param projectVersion the version of the project
 * @param timestamp when the report was made
 * @param findings what the rules found
 * @param failOnWarning when true, a warning also makes the report not passed, as it fails the build
 */
public record HygieneReport(
        String projectGroupId,
        String projectArtifactId,
        String projectVersion,
        Instant timestamp,
        List<Finding> findings,
        boolean failOnWarning
) {

    public HygieneReport {
        Objects.requireNonNull(projectGroupId);
        Objects.requireNonNull(projectArtifactId);
        Objects.requireNonNull(projectVersion);
        Objects.requireNonNull(timestamp);
        findings = List.copyOf(Objects.requireNonNull(findings));
    }

    public HygieneReport(String projectGroupId, String projectArtifactId, String projectVersion,
                         Instant timestamp, List<Finding> findings) {
        this(projectGroupId, projectArtifactId, projectVersion, timestamp, findings, false);
    }

    public long errorCount() {
        return count(Severity.ERROR);
    }

    public long warningCount() {
        return count(Severity.WARNING);
    }

    public long infoCount() {
        return count(Severity.INFO);
    }

    public boolean isPassed() {
        return errorCount() == 0 && !(failOnWarning && warningCount() > 0);
    }

    private long count(Severity severity) {
        return findings.stream().filter(f -> f.severity() == severity).count();
    }
}
