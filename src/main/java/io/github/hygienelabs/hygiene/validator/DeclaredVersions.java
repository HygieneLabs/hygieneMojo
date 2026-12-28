package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import org.apache.maven.model.Build;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Extension;
import org.apache.maven.model.InputLocationTracker;
import org.apache.maven.model.Model;
import org.apache.maven.model.Parent;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.Profile;
import org.apache.maven.project.MavenProject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

// the versions a pom uses outside <dependencies>: parent, plugins, build extensions, dependency management
// and inactive profiles
final class DeclaredVersions {

    // an entry in dependency management has no effect until something uses it
    record Declared(String kind, String groupId, String artifactId, String version,
                    boolean used, FindingLocation location) {

        String coordinates() {
            return groupId + ":" + artifactId + ":" + version;
        }
    }

    private DeclaredVersions() {}

    static List<Declared> of(ValidationContext context) {
        MavenProject project = context.getProject();
        Model raw = PomModels.raw(project);
        List<Declared> result = new ArrayList<>();

        Parent parent = raw.getParent();
        // maven knows the file only when the parent is part of this checkout, and then both are released together
        if (parent != null && project.getParentFile() == null) {
            result.add(new Declared("parent", parent.getGroupId(), parent.getArtifactId(),
                    PomModels.interpolate(project, parent.getVersion()), true,
                    PomLocations.of(context, parent, "version")));
        }

        Build build = project.getModel().getBuild();
        if (build != null) {
            // a plugin dependency can be declared in plugin management and merged into the build plugin,
            // so the same coordinates must not be reported twice
            Set<String> pluginDependencies = new HashSet<>();
            for (Plugin plugin : build.getPlugins()) {
                addPlugin(result, pluginDependencies, context, project, plugin, true);
            }
            // what is left in plugin management has no effect until a plugin uses it
            Build rawBuild = raw.getBuild();
            if (rawBuild != null && rawBuild.getPluginManagement() != null) {
                for (Plugin plugin : rawBuild.getPluginManagement().getPlugins()) {
                    addPlugin(result, pluginDependencies, context, project, plugin, false);
                }
            }
            for (Extension extension : build.getExtensions()) {
                result.add(new Declared("build extension", extension.getGroupId(), extension.getArtifactId(),
                        extension.getVersion(), true, PomLocations.of(context, extension, "version")));
            }
        }

        if (raw.getDependencyManagement() != null) {
            // imported boms are gone from the effective model
            for (Dependency dep : raw.getDependencyManagement().getDependencies()) {
                boolean bom = "import".equals(dep.getScope());
                if (!bom && isDependency(project, dep)) continue;
                result.add(new Declared(bom ? "imported BOM" : "managed dependency",
                        PomModels.interpolate(project, dep.getGroupId()),
                        PomModels.interpolate(project, dep.getArtifactId()),
                        PomModels.interpolate(project, dep.getVersion()), bom,
                        PomLocations.of(context, dep, "version")));
            }
        }

        result.removeIf(d -> d.version() == null || isSibling(context, d.groupId(), d.artifactId(), d.version()));
        return result;
    }

    private static void addPlugin(List<Declared> result, Set<String> pluginDependencies,
                                  ValidationContext context, MavenProject project, Plugin plugin,
            boolean used) {
        Declared pluginDeclared = new Declared("plugin", PomModels.interpolate(project, plugin.getGroupId()),
                PomModels.interpolate(project, plugin.getArtifactId()),
                PomModels.interpolate(project, plugin.getVersion()), used,
                PomLocations.of(context, plugin, "version"));
        if (pluginDependencies.add("plugin:" + pluginDeclared.coordinates())) {
            result.add(pluginDeclared);
        }
        // the dependencies inside a plugin run during the build too
        for (Dependency dep : plugin.getDependencies()) {
            Declared declared = new Declared("plugin dependency",
                    PomModels.interpolate(project, dep.getGroupId()),
                    PomModels.interpolate(project, dep.getArtifactId()),
                    PomModels.interpolate(project, dep.getVersion()), used,
                    PomLocations.of(context, dep, "version"));
            if (pluginDependencies.add(declared.coordinates())) {
                result.add(declared);
            }
        }
    }

    // maven leaves these out of the effective model
    static List<Declared> inInactiveProfiles(ValidationContext context) {
        MavenProject project = context.getProject();
        // a profile of the settings can have the same id as one of the pom
        Set<String> activeIds = project.getActiveProfiles().stream()
                .filter(p -> "pom".equals(p.getSource()))
                .map(Profile::getId)
                .collect(Collectors.toSet());
        List<Declared> result = new ArrayList<>();

        for (Profile profile : PomModels.raw(project).getProfiles()) {
            if (activeIds.contains(profile.getId())) continue;
            for (Dependency dep : profile.getDependencies()) {
                result.add(inProfile(context, profile, "dependency", dep.getGroupId(),
                        dep.getArtifactId(), dep.getVersion(), dep));
            }
            if (profile.getDependencyManagement() != null) {
                for (Dependency dep : profile.getDependencyManagement().getDependencies()) {
                    result.add(inProfile(context, profile, "import".equals(dep.getScope())
                                    ? "imported BOM" : "managed dependency", dep.getGroupId(),
                            dep.getArtifactId(), dep.getVersion(), dep));
                }
            }
            if (profile.getBuild() != null) {
                for (Plugin plugin : profile.getBuild().getPlugins()) {
                    result.add(inProfile(context, profile, "plugin", plugin.getGroupId(),
                            plugin.getArtifactId(), plugin.getVersion(), plugin));
                }
            }
        }

        result.removeIf(d -> d.version() == null || isSibling(context, d.groupId(), d.artifactId(), d.version()));
        return result;
    }

    private static Declared inProfile(ValidationContext context, Profile profile, String kind, String groupId,
                                      String artifactId, String version, InputLocationTracker element) {
        MavenProject project = context.getProject();
        Properties properties = profile.getProperties();
        return new Declared(kind + " in profile '" + profile.getId() + "'",
                PomModels.interpolate(project, properties, groupId),
                PomModels.interpolate(project, properties, artifactId),
                PomModels.interpolate(project, properties, version), false,
                PomLocations.of(context, element, "version"));
    }

    // those are checked with the version that is really used
    private static boolean isDependency(MavenProject project, Dependency managed) {
        return project.getDependencies().stream().anyMatch(d ->
                d.getArtifactId().equals(PomModels.interpolate(project, managed.getArtifactId()))
                        && d.getGroupId().equals(PomModels.interpolate(project, managed.getGroupId())));
    }

    // modules of the same build are released together. the reactor doesn't list them
    // when maven runs inside a single module, so matching coordinates count too
    static boolean isSibling(ValidationContext context, String groupId, String artifactId, String version) {
        MavenProject project = context.getProject();
        return context.isReactorModule(groupId, artifactId, version)
                || (project.getGroupId().equals(groupId) && project.getVersion().equals(version));
    }
}
