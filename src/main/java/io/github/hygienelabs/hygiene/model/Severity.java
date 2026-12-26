package io.github.hygienelabs.hygiene.model;

/**
 * How serious a finding is. Only {@link #ERROR} fails the build by default;
 * {@link #WARNING} fails it only when {@code failOnWarning} is set, and
 * {@link #INFO} never does.
 */
public enum Severity {

    /** Worth knowing, but never a reason to fail the build. */
    INFO,

    /** Probably wrong. Reported, and fails the build only with {@code failOnWarning}. */
    WARNING,

    /** Wrong. Fails the build, unless {@code failOnError} is turned off. */
    ERROR
}
