package io.github.hygienelabs.hygiene.spi;

import io.github.hygienelabs.hygiene.validator.ValidatorFileUtils;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * File helpers for rule authors. These are the supported ones; the internal
 * {@code ValidatorFileUtils} they delegate to may change without notice.
 */
public final class FileUtils {

    private FileUtils() {}

    /**
     * Whether a directory with this name is build output or tool state that a
     * scan should not descend into: {@code target}, {@code .git}, {@code .idea},
     * {@code .mvn} and {@code node_modules}, plus the names in
     * {@code additionalSkips}.
     *
     * @param dirName the name of the directory, without any path
     * @param additionalSkips more names to skip, or {@code null} for none
     * @return {@code true} when the directory should be skipped
     */
    public static boolean shouldSkipDirectory(String dirName, List<String> additionalSkips) {
        return ValidatorFileUtils.shouldSkipDirectory(dirName, additionalSkips);
    }

    /**
     * Whether the file name of {@code path} ends with one of the extensions.
     * The comparison ignores case, so {@code App.YML} matches {@code .yml}.
     *
     * @param path the path to check; only its file name is looked at
     * @param extensions the extensions, with the dot, such as {@code .yml}
     * @return {@code true} when the file name ends with one of them
     */
    public static boolean hasExtension(Path path, String... extensions) {
        Path name = path.getFileName();
        return name != null && ValidatorFileUtils.hasExtension(name.toString(), Set.of(extensions));
    }

    /**
     * The lines of a file, or an empty list when the file cannot be read or is
     * not valid text in the default charset. A rule that scans files does not
     * have to handle unreadable ones itself.
     *
     * @param file the file to read
     * @return the lines, empty when the file cannot be read
     */
    public static List<String> readLinesSilently(File file) {
        return ValidatorFileUtils.readLinesSilently(file);
    }

    /**
     * The path of {@code file} relative to {@code root}, with forward slashes
     * on every operating system, ready for a
     * {@link io.github.hygienelabs.hygiene.model.FindingLocation}. When there
     * is no relative path, for example across Windows drives, the absolute
     * path is returned instead.
     *
     * @param root the directory the path is relative to, usually the module
     * @param file the file to name
     * @return the relative path, with forward slashes
     */
    public static String relativePath(File root, File file) {
        return ValidatorFileUtils.relativePath(root, file);
    }
}
