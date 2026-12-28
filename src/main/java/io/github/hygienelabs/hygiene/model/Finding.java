package io.github.hygienelabs.hygiene.model;

import java.util.Objects;

/**
 * One thing a rule found. The {@code of} methods cover the common cases, with
 * and without a rule id and a location.
 *
 * @param severity how serious the finding is; {@link Severity#ERROR} fails the build
 * @param validatorName the name the finding appears under, usually the rule's display name
 * @param message what is wrong, in one line
 * @param ruleId the id of the rule, such as {@code ACME-001}, or {@code null} for none
 * @param location where the finding is, or {@code null} when it has no file
 */
public record Finding(
        Severity severity,
        String validatorName,
        String message,
        String ruleId,
        FindingLocation location
) {

    public Finding {
        Objects.requireNonNull(severity, "severity must not be null");
        Objects.requireNonNull(validatorName, "validatorName must not be null");
        Objects.requireNonNull(message, "message must not be null");
        if (validatorName.isBlank()) throw new IllegalArgumentException("validatorName must not be blank");
        if (message.isBlank()) throw new IllegalArgumentException("message must not be blank");
        if (ruleId != null && ruleId.isBlank()) throw new IllegalArgumentException("ruleId must not be blank");
    }

    /**
     * A finding without a rule id and without a location.
     *
     * @param severity how serious the finding is
     * @param validatorName the name the finding appears under
     * @param message what is wrong, in one line
     * @return the finding
     */
    public static Finding of(Severity severity, String validatorName, String message) {
        return new Finding(severity, validatorName, message, null, null);
    }

    /**
     * A finding with a rule id, but without a location.
     *
     * @param severity how serious the finding is
     * @param validatorName the name the finding appears under
     * @param message what is wrong, in one line
     * @param ruleId the id of the rule, such as {@code ACME-001}
     * @return the finding
     */
    public static Finding of(Severity severity, String validatorName, String message, String ruleId) {
        return new Finding(severity, validatorName, message, ruleId, null);
    }

    /**
     * A finding with a rule id and a location in a file.
     *
     * @param severity how serious the finding is
     * @param validatorName the name the finding appears under
     * @param message what is wrong, in one line
     * @param ruleId the id of the rule, such as {@code ACME-001}
     * @param location where the finding is
     * @return the finding
     */
    public static Finding of(Severity severity, String validatorName, String message,
                             String ruleId, FindingLocation location) {
        return new Finding(severity, validatorName, message, ruleId, location);
    }

    /**
     * The finding as one line for the build log, such as
     * {@code [ACME-001 Artifact id prefix] artifactId must start with acme-}.
     *
     * @return the log line
     */
    public String toLogLine() {
        String tag = ruleId == null ? validatorName : ruleId + " " + validatorName;
        return "[" + tag + "] " + message;
    }
}
