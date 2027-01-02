package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import org.apache.maven.model.InputLocation;
import org.apache.maven.model.InputLocationTracker;
import org.apache.maven.model.Parent;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.Objects;

final class PomLocations {

    // a chain of parents in one repository is short, this only stops a broken one
    private static final int MAX_PARENTS = 50;

    private PomLocations() {}

    static FindingLocation of(ValidationContext context, InputLocationTracker element, String key) {
        File root = context.getProjectRoot();
        File pom = context.getProject().getFile();
        String pomPath = pom != null ? ValidatorFileUtils.relativePath(root, pom) : "pom.xml";

        if (element == null) return FindingLocation.file(pomPath);

        InputLocation loc = element.getLocation(key);
        if (loc == null) loc = element.getLocation("");
        if (loc == null || loc.getLineNumber() < 1) return FindingLocation.file(pomPath);

        // maven 4 gives no place for a parent from the local repository, only its name
        if (loc.getSource() != null && loc.getSource().getLocation() == null) return parentOf(context, pomPath);

        // the element can come from a parent pom, point at that file instead
        String sourcePath = pomPath;
        if (loc.getSource() != null && loc.getSource().getLocation() != null) {
            File source = sourceFile(loc.getSource().getLocation());
            if (source.isFile()) {
                // a parent from the local repository is not in the repository, nobody can open it there.
                // the <parent> of the project's own pom is what brings it in
                if (isExternal(context, source)) return parentOf(context, pomPath);
                sourcePath = ValidatorFileUtils.relativePath(root, source);
            }
        }
        return FindingLocation.at(sourcePath, loc.getLineNumber());
    }

    // the <parent> that names the external pom. for a module that is in the pom of the repository
    // at the top, not in its own, so every module points at the same line and the finding shows up once
    private static FindingLocation parentOf(ValidationContext context, String pomPath) {
        MavenProject naming = context.getProject();
        for (int depth = 0; depth < MAX_PARENTS; depth++) {
            MavenProject parent = naming.getParent();
            if (parent == null || parent.getFile() == null || isExternal(context, parent.getFile())) break;
            naming = parent;
        }
        String path = naming == context.getProject() || naming.getFile() == null
                ? pomPath : ValidatorFileUtils.relativePath(context.getProjectRoot(), naming.getFile());

        Parent element = PomModels.raw(naming).getParent();
        InputLocation loc = element != null ? element.getLocation("") : null;
        return loc != null && loc.getLineNumber() > 0
                ? FindingLocation.at(path, loc.getLineNumber())
                : FindingLocation.file(path);
    }

    // maven 3 gives the place of a pom as a path, maven 4 as a file uri
    private static File sourceFile(String location) {
        if (location.regionMatches(true, 0, "file:", 0, 5)) {
            try {
                return new File(URI.create(location));
            } catch (IllegalArgumentException e) {
                // not a uri after all, take it as a path
            }
        }
        return new File(location);
    }

    // a pom in the local repository, also when that is inside the project (-Dmaven.repo.local=.m2),
    // or on another drive on windows, where no relative path leads to it
    static boolean isExternal(ValidationContext context, File source) {
        File localRepository = context.getLocalRepositoryDir();
        if (localRepository != null && isInside(localRepository, source)) return true;
        File root = context.getProjectRoot();
        return root != null && !Objects.equals(absolute(root).getRoot(), absolute(source).getRoot());
    }

    static boolean isInside(File dir, File file) {
        if (absolute(file).startsWith(absolute(dir))) return true;
        // /tmp can be a link, compare where both really are
        try {
            return file.toPath().toRealPath().startsWith(dir.toPath().toRealPath());
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static Path absolute(File file) {
        return file.toPath().toAbsolutePath().normalize();
    }

    static FindingLocation pom(ValidationContext context) {
        return of(context, null, null);
    }
}
