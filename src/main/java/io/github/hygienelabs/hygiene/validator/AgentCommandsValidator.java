package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import org.apache.maven.model.Model;
import org.apache.maven.model.Parent;
import org.apache.maven.model.Profile;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.pull.XmlPullParserException;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

// maven commands in the instructions for ai agents that name something the project doesn't have
public final class AgentCommandsValidator implements HygieneValidator {

    static final String OUTDATED_COMMAND = "HM-AI-006";

    private static final Pattern SOURCE = Pattern.compile(".*\\.(java|kt|groovy|scala)");
    // projects that the integration tests and tests build, their parents don't matter
    private static final Pattern FIXTURE = Pattern.compile("(^|.*/)src/(it|test)/.*");

    @Override
    public ValidationScope scope() {
        return ValidationScope.ROOT_ONLY;
    }

    @Override
    public List<Finding> validate(ValidationContext context) {
        List<Finding> findings = new ArrayList<>();
        List<String> files = RepositoryFiles.list(context);
        Project project = null;
        for (String path : files) {
            if (!AgentFiles.isInstruction(path)) continue;
            for (MavenCommands.Use use : MavenCommands.find(RepositoryFiles.readLines(context, path))) {
                // reading all poms is only worth it when there is something to compare
                if (project == null) project = Project.read(context, files);
                Finding finding = check(context, project, path, use);
                if (finding != null) findings.add(finding);
            }
        }
        return List.copyOf(findings);
    }

    private Finding check(ValidationContext context, Project project, String path, MavenCommands.Use use) {
        String name = use.name();
        return switch (use.kind()) {
            case PROFILE -> !project.allParentsKnown || project.profiles.contains(name) ? null
                    : finding(Severity.INFO, path, use, "profile", "no pom has a profile with this id");
            case MODULE -> hasModule(context, project, path, name) ? null
                    : finding(Severity.WARNING, path, use, "module", "the project has no such module");
            case TEST -> project.hasClass(context, name) ? null
                    : finding(Severity.INFO, path, use, "test class", "there is no source file or class with this name");
        };
    }

    private static boolean hasModule(ValidationContext context, Project project, String path, String name) {
        int colon = name.indexOf(':');
        if (colon == 0) return project.artifacts.contains(name.substring(1));
        if (colon > 0) return project.coordinates.contains(name);

        Path root = context.getProjectRoot().toPath().toAbsolutePath().normalize();
        Path file = root.resolve(path);
        // the command can be meant for the folder of the instruction file, or for the root
        for (Path base : List.of(file.getParent(), root)) {
            Path target = base.resolve(name.replace('\\', '/')).normalize();
            // outside of the repository we can't know
            if (!target.startsWith(root) || Files.isRegularFile(target.resolve("pom.xml"))
                    || Files.isRegularFile(target) && target.toString().endsWith(".xml")
                    || project.directories.contains(target)) {
                return true;
            }
        }
        return false;
    }

    private Finding finding(Severity severity, String path, MavenCommands.Use use, String what, String reason) {
        return Finding.of(severity, getClass().getSimpleName(),
                "Maven command at " + path + ":" + use.line() + " names the " + what + " '" + use.name() + "', but "
                        + reason + " — an agent that follows it fails or tests the wrong thing. Update the command.",
                OUTDATED_COMMAND, FindingLocation.at(path, use.line()));
    }

    // what the commands can name
    private static final class Project {

        // the super pom of maven 3 has this one
        private final Set<String> profiles = new HashSet<>(Set.of("release-profile"));
        private final Set<String> artifacts = new HashSet<>();
        private final Set<String> coordinates = new HashSet<>();
        private final Set<Path> directories = new HashSet<>();
        private final List<String> sources = new ArrayList<>();
        private boolean allParentsKnown = true;
        private Set<String> declared;

        static Project read(ValidationContext context, List<String> files) {
            Project project = new Project();
            List<MavenProject> loaded = new ArrayList<>(context.getReactorProjects());
            loaded.add(context.getProject());
            loaded.forEach(project::addWithParents);

            List<Parent> parents = new ArrayList<>();
            for (String path : files) {
                if (SOURCE.matcher(path).matches()) project.sources.add(path);
                if (!ValidatorFileUtils.fileName(path).equals("pom.xml")) continue;

                Model model = model(new File(context.getProjectRoot(), path));
                if (model == null) continue;
                project.add(model);
                if (model.getParent() != null && !FIXTURE.matcher(path).matches()) parents.add(model.getParent());
            }
            // a parent that is neither in the repository nor loaded by maven can have any profile
            project.allParentsKnown &= parents.stream()
                    .allMatch(p -> project.coordinates.contains(p.getGroupId() + ":" + p.getArtifactId()));
            return project;
        }

        private void addWithParents(MavenProject module) {
            if (module.getBasedir() != null) directories.add(module.getBasedir().toPath().toAbsolutePath().normalize());
            try {
                for (MavenProject p = module; p != null; p = p.getParent()) {
                    add(p.getModel());
                    add(PomModels.raw(p));
                }
            } catch (IllegalStateException e) {
                // maven builds a parent when it is asked for, and that can fail
                allParentsKnown = false;
            }
        }

        private void add(Model model) {
            String group = model.getGroupId() != null || model.getParent() == null
                    ? model.getGroupId() : model.getParent().getGroupId();
            artifacts.add(model.getArtifactId());
            coordinates.add(group + ":" + model.getArtifactId());
            for (Profile profile : model.getProfiles()) profiles.add(profile.getId());
        }

        // null for a broken pom or a template, maven tells about the ones it needs
        private static Model model(File pom) {
            if (ValidatorFileUtils.isLink(pom)) return null;
            try (InputStream in = Files.newInputStream(pom.toPath())) {
                return new MavenXpp3Reader().read(in, false);
            } catch (IOException | XmlPullParserException e) {
                return null;
            }
        }

        boolean hasClass(ValidationContext context, String name) {
            String wanted = "/" + name.replace('.', '/') + ".";
            if (sources.stream().anyMatch(path -> ("/" + path).contains(wanted)
                    && ("/" + path).lastIndexOf('.') == ("/" + path).indexOf(wanted) + wanted.length() - 1)) {
                return true;
            }
            // a file can declare a class with another name, mostly in kotlin and groovy
            if (declared == null) {
                declared = new HashSet<>();
                Pattern type = Pattern.compile("\\b(?:class|record|object)\\s+(\\w+)");
                for (String path : sources) {
                    for (String line : RepositoryFiles.readLines(context, path)) {
                        type.matcher(line).results().forEach(m -> declared.add(m.group(1)));
                    }
                }
            }
            return declared.contains(name);
        }
    }
}
