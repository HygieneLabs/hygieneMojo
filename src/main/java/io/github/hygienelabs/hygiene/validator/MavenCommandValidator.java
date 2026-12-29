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

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// commands for ai agents that name a profile or a module the project does not have
public final class MavenCommandValidator implements HygieneValidator {

    static final String OUTDATED_COMMAND = "HM-AI-006";

    @Override
    public ValidationScope scope() {
        return ValidationScope.ROOT_ONLY;
    }

    @Override
    public List<Finding> validate(ValidationContext context) {
        List<String> files = RepositoryFiles.list(context);
        if (files.stream().noneMatch(AgentFiles::isInstruction)) return List.of();

        Names names = names(context, files);
        List<Finding> findings = new ArrayList<>();
        for (String path : files) {
            if (!AgentFiles.isInstruction(path)) continue;
            String folder = path.substring(0, path.lastIndexOf('/') + 1);

            for (MavenCommands.Ref ref : MavenCommands.find(RepositoryFiles.readLines(context, path))) {
                String name = ref.name();
                if (ref.kind().equals("module")) {
                    // a path can be relative to the root or to the folder of the file
                    if (!names.modules.contains(name)
                            && !names.modules.contains(normalize(name))
                            && !names.modules.contains(normalize(folder + name))) {
                        findings.add(finding(Severity.WARNING, "module", name, path, ref.line()));
                    }
                } else if (names.complete && !names.profiles.contains(name)) {
                    findings.add(finding(Severity.INFO, "profile", name, path, ref.line()));
                }
            }
        }
        return List.copyOf(findings);
    }

    private static final class Names {
        final Set<String> profiles = new HashSet<>();
        final Set<String> modules = new HashSet<>();
        // false when a parent pom could not be read, it may declare any profile
        boolean complete = true;
    }

    private static Names names(ValidationContext context, List<String> files) {
        Names names = new Names();
        Set<String> known = new HashSet<>();
        List<Parent> parents = new ArrayList<>();

        // the projects maven loaded, with their parents from outside the repository
        List<MavenProject> projects = new ArrayList<>(context.getReactorProjects());
        projects.add(context.getProject());
        for (MavenProject start : projects) {
            for (MavenProject project = start; project != null; project = project.getParent()) {
                Model model = PomModels.raw(project);
                known.add(project.getGroupId() + ":" + project.getArtifactId());
                addProfiles(model, names);
                if (model.getParent() != null) parents.add(model.getParent());
            }
        }

        // every pom in the repository, also modules that are not in this build
        for (String path : files) {
            if (!ValidatorFileUtils.fileName(path).equals("pom.xml")) continue;
            if (path.startsWith("target/") || path.contains("/target/")) continue;
            String directory = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : ".";
            names.modules.add(directory);

            Model model = read(new File(context.getProjectRoot(), path));
            if (model == null) continue;
            addProfiles(model, names);
            Parent parent = model.getParent();
            if (parent != null) parents.add(parent);

            if (model.getArtifactId() == null) continue;
            String groupId = model.getGroupId() != null || parent == null
                    ? model.getGroupId() : parent.getGroupId();
            names.modules.add(":" + model.getArtifactId());
            names.modules.add(groupId + ":" + model.getArtifactId());
            known.add(groupId + ":" + model.getArtifactId());
        }

        names.complete = parents.stream()
                .allMatch(p -> known.contains(p.getGroupId() + ":" + p.getArtifactId()));
        return names;
    }

    private static void addProfiles(Model model, Names names) {
        for (Profile profile : model.getProfiles()) names.profiles.add(profile.getId());
    }

    private static Model read(File pom) {
        try (InputStream in = Files.newInputStream(pom.toPath())) {
            return new MavenXpp3Reader().read(in, false);
        } catch (Exception e) {
            // a broken pom is reported by maven itself
            return null;
        }
    }

    private static String normalize(String path) {
        String normalized = Path.of(path.replace('\\', '/')).normalize().toString().replace('\\', '/');
        return normalized.isEmpty() ? "." : normalized;
    }

    private Finding finding(Severity severity, String kind, String name, String path, int line) {
        return Finding.of(severity, getClass().getSimpleName(),
                "Maven command at " + path + ":" + line + " uses the " + kind + " '" + name
                        + "', which the project does not have. Update the command.",
                OUTDATED_COMMAND, FindingLocation.at(path, line));
    }
}