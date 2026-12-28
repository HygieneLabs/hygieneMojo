package io.github.hygienelabs.hygiene.spi;

import io.github.hygienelabs.hygiene.validator.ValidationScope;

/**
 * A base class for custom rules. It runs the rule in every module; override
 * {@link #scope()} to return {@link ValidationScope#ROOT_ONLY} for a rule that
 * looks at the whole repository and should run only once.
 */
public abstract class AbstractHygieneRule implements HygieneRule {

    /**
     * {@inheritDoc}
     *
     * <p>The default is {@link ValidationScope#PER_MODULE}: the rule runs in
     * every module of the build.
     */
    @Override
    public ValidationScope scope() {
        return ValidationScope.PER_MODULE;
    }
}
