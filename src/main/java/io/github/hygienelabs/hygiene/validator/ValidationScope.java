package io.github.hygienelabs.hygiene.validator;

/**
 * When a rule runs in a build with several modules.
 */
public enum ValidationScope {

    /**
     * Once, in the module where Maven was started. For checks that look at the
     * whole repository, such as the files in its root, so they do not repeat
     * for every module.
     */
    ROOT_ONLY,

    /** In every module, with that module's project and files. */
    PER_MODULE
}
