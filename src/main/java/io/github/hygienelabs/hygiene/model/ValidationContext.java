package io.github.hygienelabs.hygiene.model;

import org.apache.maven.model.Dependency;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.util.List;
import java.util.Objects;

/**
 * What a rule gets for the module being checked: its Maven project, the
 * configuration, and a few facts about the build around it. A new context is
 * created for every module execution.
 */
public final class ValidationContext {
    private final MavenProject       project;
    private final int                maxFileSizeMb;
    private final HygieneConfiguration configuration;
    private final boolean executionRoot;
    private final File localRepositoryDir;
    private final List<MavenProject> reactorProjects;
    private final boolean offline;

    private ValidationContext(Builder builder) {
        this.project       = Objects.requireNonNull(builder.project,        "project must not be null");
        this.maxFileSizeMb = builder.maxFileSizeMb;
        this.configuration = Objects.requireNonNull(builder.configuration,  "configuration must not be null");
        this.executionRoot = builder.executionRoot;
        this.localRepositoryDir = builder.localRepositoryDir;
        this.reactorProjects = builder.reactorProjects;
        this.offline = builder.offline;
    }

    /**
     * The Maven project of the module being checked, with its effective model
     * and its raw model.
     *
     * @return the project
     */
    public MavenProject getProject() {
        return project;
    }

    /**
     * The base directory of the module being checked. Scan from here, and make
     * finding paths relative to it.
     *
     * @return the module base directory
     */
    public File getProjectRoot() {
        return project.getBasedir();
    }

    /**
     * The large-file threshold from the configuration, in megabytes.
     *
     * @return the threshold in megabytes
     */
    public int getMaxFileSizeMb() {
        return maxFileSizeMb;
    }

    /**
     * The plugin configuration, with the settings the user chose.
     *
     * @return the configuration
     */
    public HygieneConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * Whether this module is where Maven was started. A rule with scope
     * {@code ROOT_ONLY} runs only where this is {@code true}.
     *
     * @return {@code true} at the root of the build
     */
    public boolean isExecutionRoot() {
        return executionRoot;
    }

    /**
     * Maven's local repository directory, where downloaded artifacts are kept.
     *
     * @return the local repository, or {@code null} when Maven did not provide one
     */
    public File getLocalRepositoryDir() {
        return localRepositoryDir;
    }

    /**
     * Whether a dependency is another module of this build, instead of an
     * artifact from a repository. Useful to leave the build's own modules out
     * of checks that are meant for outside dependencies, such as version or
     * vulnerability checks.
     *
     * @param dep the dependency to check
     * @return {@code true} when it is a module of the current build
     */
    public boolean isReactorModule(Dependency dep) {
        return isReactorModule(dep.getGroupId(), dep.getArtifactId(), dep.getVersion());
    }

    /**
     * Whether the coordinates name a module of this build. All three have to
     * match, including the version.
     *
     * @param groupId the groupId to check
     * @param artifactId the artifactId to check
     * @param version the version to check
     * @return {@code true} when it is a module of the current build
     */
    public boolean isReactorModule(String groupId, String artifactId, String version) {
        return reactorProjects.stream().anyMatch(p -> p.getGroupId().equals(groupId)
                && p.getArtifactId().equals(artifactId)
                && p.getVersion().equals(version));
    }

    /**
     * Every project of the current build.
     *
     * @return the reactor projects, empty outside a reactor
     */
    public List<MavenProject> getReactorProjects() {
        return reactorProjects;
    }

    /**
     * Whether Maven runs offline, with {@code -o}. A rule that would need the
     * network should skip its check then.
     *
     * @return {@code true} when Maven is offline
     */
    public boolean isOffline() {
        return offline;
    }

    /**
     * The project the build started in, where data for the whole build can be
     * kept. Outside a reactor, this is the project being checked.
     *
     * @return the root project of the build
     */
    public MavenProject getReactorRoot() {
        return reactorProjects.stream().filter(MavenProject::isExecutionRoot).findFirst().orElse(project);
    }

    /**
     * A builder for a context, mainly for tests. Only the project has to be set.
     *
     * @return a new builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Builds a {@link ValidationContext}. The defaults are a 10 MB large-file
     * threshold, a default configuration, execution root {@code true}, no local
     * repository, no reactor projects and online.
     */
    public static final class Builder {
        private MavenProject         project;
        private int                  maxFileSizeMb = 10;
        private HygieneConfiguration configuration = new HygieneConfiguration();
        private boolean              executionRoot = true;
        private File                 localRepositoryDir;
        private List<MavenProject>   reactorProjects = List.of();
        private boolean              offline;

        private Builder() {}

        /**
         * The Maven project of the module being checked. Required.
         *
         * @param project the project
         * @return this builder
         */
        public Builder project(MavenProject project) {
            this.project = project;
            return this;
        }

        /**
         * The large-file threshold, in megabytes.
         *
         * @param maxFileSizeMb the threshold, must be positive
         * @return this builder
         */
        public Builder maxFileSizeMb(int maxFileSizeMb) {
            if (maxFileSizeMb <= 0) {
                throw new IllegalArgumentException(
                        "maxFileSizeMb must be positive, got: " + maxFileSizeMb);
            }
            this.maxFileSizeMb = maxFileSizeMb;
            return this;
        }

        /**
         * The plugin configuration.
         *
         * @param configuration the configuration
         * @return this builder
         */
        public Builder configuration(HygieneConfiguration configuration) {
            this.configuration = Objects.requireNonNull(configuration);
            return this;
        }

        /**
         * Whether this module is where Maven was started.
         *
         * @param executionRoot {@code true} at the root of the build
         * @return this builder
         */
        public Builder executionRoot(boolean executionRoot) {
            this.executionRoot = executionRoot;
            return this;
        }

        /**
         * Maven's local repository directory, or {@code null} for none.
         *
         * @param localRepositoryDir the local repository
         * @return this builder
         */
        public Builder localRepositoryDir(File localRepositoryDir) {
            this.localRepositoryDir = localRepositoryDir;
            return this;
        }

        /**
         * All modules of the build, for
         * {@link ValidationContext#isReactorModule(org.apache.maven.model.Dependency)}. A
         * {@code null} list counts as no reactor projects.
         *
         * @param reactorProjects the modules of the build
         * @return this builder
         */
        public Builder reactorProjects(List<MavenProject> reactorProjects) {
            this.reactorProjects = reactorProjects != null ? List.copyOf(reactorProjects) : List.of();
            return this;
        }

        /**
         * Whether Maven runs offline, with {@code -o}.
         *
         * @param offline {@code true} when Maven is offline
         * @return this builder
         */
        public Builder offline(boolean offline) {
            this.offline = offline;
            return this;
        }

        /**
         * The context, with the values set on this builder.
         *
         * @return the context
         */
        public ValidationContext build() {
            return new ValidationContext(this);
        }
    }
}
