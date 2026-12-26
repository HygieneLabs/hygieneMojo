package io.github.hygienelabs.hygiene.spi;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import io.github.hygienelabs.hygiene.validator.ValidationScope;

import java.util.List;

/**
 * A custom check. Implement this interface, or extend {@link AbstractHygieneRule},
 * and list the class in
 * {@code META-INF/services/io.github.hygienelabs.hygiene.spi.HygieneRule} in your
 * jar. The plugin then runs the rule next to its own checks.
 */
public interface HygieneRule {

    /**
     * The stable id of this rule, such as {@code ACME-001}. It is shown next to
     * the display name in the log and in the reports, so keep it unchanged once
     * people use the rule.
     *
     * @return the rule id
     */
    String ruleId();

    /**
     * The human-readable name of this rule. Findings appear under this name in
     * the log and in both reports.
     *
     * @return the display name
     */
    String displayName();

    /**
     * When this rule runs: in every module, or only once at the root of the
     * build. See {@link ValidationScope}.
     *
     * @return the scope of this rule
     */
    ValidationScope scope();

    /**
     * Checks one module and returns what is wrong. Return an empty list when
     * everything is fine. If this method throws, the error is logged and the
     * build continues without the findings of this rule.
     *
     * @param context the module being checked and the configuration
     * @return the findings, empty when there is nothing to report
     */
    List<Finding> evaluate(ValidationContext context);
}
