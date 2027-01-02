package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.ValidationContext;

import java.io.File;
import java.io.IOException;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

public final class ValidatorFileUtils {
    static final Set<String> DEFAULT_SKIP_DIRS = Set.of(
            "target",
            ".git",
            ".idea",
            ".mvn",
            "node_modules"
    );
    private static final String BUILD_DIRECTORY = "target";
    private static final Pattern PACKAGE_NAMED_TARGET =
            Pattern.compile("(.*/)?src/[^/]+/(java|kotlin|groovy|scala)/(.*/)?" + BUILD_DIRECTORY);
    static final Set<String> SCRIPT_EXTENSIONS = Set.of(".js", ".mjs", ".cjs", ".jsx", ".ts", ".tsx");
    private static final int MAX_SCRIPT_LINE = 500;

    private ValidatorFileUtils() {}

    static boolean shouldSkipDirectory(File dir, ValidationContext context) {
        if (isOtherRepository(dir)) return true;
        List<String> additional = context.getConfiguration().getAdditionalSkipDirectories();
        if (dir.getName().equals(BUILD_DIRECTORY)
                && isPackageNamedTarget(context.getProjectRoot(), relativePath(context.getProjectRoot(), dir))) {
            return additional != null && additional.contains(BUILD_DIRECTORY);
        }
        return shouldSkipDirectory(dir.getName(), additional);
    }

    // a folder below the project root with its own .git is another repository: a submodule, where .git is a file,
    // or a clone, where it is a folder. Its files belong to that repository, which has its own .gitignore
    static boolean isOtherRepository(File dir) {
        return new File(dir, ".git").exists();
    }

    // com/acme/target below src/main/java is a package. elsewhere in src it can be a build folder,
    // for example next to the Cargo.toml of native code
    static boolean isPackageNamedTarget(File root, String relativeDir) {
        if (!PACKAGE_NAMED_TARGET.matcher(relativeDir).matches()) return false;
        String parent = relativeDir.substring(0, relativeDir.length() - BUILD_DIRECTORY.length());
        return !new File(root, parent + "pom.xml").isFile();
    }

    public static boolean shouldSkipDirectory(String dirName, List<String> additionalSkips) {
        return DEFAULT_SKIP_DIRS.contains(dirName)
                || (additionalSkips != null && additionalSkips.contains(dirName));
    }

    // git stores a link, not what it points to. that can be a parent directory, a device or a file of another project
    static boolean isLink(File file) {
        try {
            return Files.isSymbolicLink(file.toPath());
        } catch (InvalidPathException e) {
            // the machine's character set doesn't have the letters of this name
            return false;
        }
    }

    // null when the directory can't be read, like File.listFiles
    static File[] listWithoutLinks(File directory) {
        return directory.listFiles(entry -> !isLink(entry));
    }

    // App.YML is common on windows and macos, where the case of a name doesn't matter
    public static boolean hasExtension(String fileName, Set<String> extensions) {
        int nameLength = fileName.length();
        for (String ext : extensions) {
            int extLength = ext.length();
            if (nameLength >= extLength && fileName.regionMatches(true, nameLength - extLength, ext, 0, extLength)) {
                return true;
            }
        }
        return false;
    }

    public static String relativePath(File root, File file) {
        if (root == null) return file.getPath().replace(File.separatorChar, '/');
        Path base = root.toPath().toAbsolutePath().normalize();
        Path target = file.toPath().toAbsolutePath().normalize();
        // on windows there is no relative path from one drive to another
        if (!Objects.equals(base.getRoot(), target.getRoot())) return target.toString().replace(File.separatorChar, '/');
        return base.relativize(target).toString().replace(File.separatorChar, '/');
    }

    // src/test at any depth so module test dirs are skipped when scanning from the reactor root
    static boolean isTestSourceDirectory(File projectRoot, File directory) {
        String rel = "/" + relativePath(projectRoot, directory) + "/";
        return rel.contains("/src/test/");
    }

    public static List<String> readLinesSilently(File file) {
        try {
            return Files.readAllLines(file.toPath());
        } catch (MalformedInputException e) {
            return readLinesWithBrokenBytes(file);
        } catch (IOException e) {
            return Collections.emptyList();
        }
    }

    // one broken byte must not hide the whole file: utf-8 decoding replaces only
    // the broken bytes and keeps the rest, hidden characters included.
    // a zero byte means a binary file, but agent instruction files are read anyway
    private static List<String> readLinesWithBrokenBytes(File file) {
        try {
            byte[] bytes = Files.readAllBytes(file.toPath());
            if (!AgentFiles.isInstruction(file.getPath().replace(File.separatorChar, '/'))) {
                for (byte b : bytes) {
                    if (b == 0) {
                        return Collections.emptyList();
                    }
                }
            }
            return new String(bytes, StandardCharsets.UTF_8).lines().toList();
        } catch (IOException e) {
            return Collections.emptyList();
        }
    }

    // nobody writes lines like that, they come from a bundler or a minifier
    static boolean isBundledScript(String fileName, String line) {
        return hasExtension(fileName, Set.of(".min.js"))
                || (line.length() > MAX_SCRIPT_LINE && hasExtension(fileName, SCRIPT_EXTENSIONS));
    }

    static String fileName(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    static List<String> readGitignoreLines(File projectRoot) {
        File gitignore = new File(projectRoot, ".gitignore");
        if (!gitignore.exists() || !gitignore.isFile()) {
            return Collections.emptyList();
        }
        return readLinesSilently(gitignore);
    }
}
