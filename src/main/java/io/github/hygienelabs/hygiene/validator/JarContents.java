package io.github.hygienelabs.hygiene.validator;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

// the libraries inside a jar. maven writes a pom.properties into each jar that it builds, and it stays there
// when the jar is packed into another one, as a file or as single classes
final class JarContents {

    // an ear with a war with a jar that contains a library
    private static final int MAX_DEPTH = 4;
    private static final int MAX_PROPERTIES_SIZE = 64 * 1024;

    private static final Pattern POM_PROPERTIES = Pattern.compile(
            "(?:.*/)?META-INF/maven/([^/]+)/([^/]+)/pom\\.properties");
    private static final Pattern ARCHIVE = Pattern.compile("(?i).*\\.[jw]ar");

    // name is group:artifact. version is null when it isn't known, inside when the library is in the jar itself
    record Library(String name, String version, String inside) {}

    private JarContents() {}

    static List<Library> libraries(File jar) throws IOException {
        List<Library> found = new ArrayList<>();
        // an executable jar of spring boot can start with a shell script, a stream finds nothing in it
        try (ZipFile zip = new ZipFile(jar)) {
            for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                ZipEntry entry = entries.nextElement();
                if (!isRelevant(entry)) continue;
                try (InputStream in = zip.getInputStream(entry)) {
                    read(entry.getName(), in, null, 1, found);
                }
            }
        }
        return found;
    }

    private static boolean isRelevant(ZipEntry entry) {
        return POM_PROPERTIES.matcher(entry.getName()).matches() || ARCHIVE.matcher(entry.getName()).matches();
    }

    private static void read(String name, InputStream in, String inside, int depth, List<Library> found) throws IOException {
        Matcher properties = POM_PROPERTIES.matcher(name);
        if (properties.matches()) {
            found.add(new Library(properties.group(1) + ":" + properties.group(2), version(in), inside));
        } else if (depth < MAX_DEPTH) {
            // the entry belongs to the archive around it, so the stream stays open
            ZipInputStream nested = new ZipInputStream(in);
            try {
                for (ZipEntry entry = nested.getNextEntry(); entry != null; entry = nested.getNextEntry()) {
                    if (isRelevant(entry)) read(entry.getName(), nested, name, depth + 1, found);
                }
            } catch (IOException | IllegalArgumentException e) {
                // no jar after all, a damaged one, or names that aren't UTF-8. the others still count
            }
        }
    }

    private static String version(InputStream in) throws IOException {
        Properties properties = new Properties();
        try {
            properties.load(new ByteArrayInputStream(in.readNBytes(MAX_PROPERTIES_SIZE)));
        } catch (IllegalArgumentException e) {
            return null;
        }
        String version = properties.getProperty("version", "").strip();
        return version.isEmpty() || version.contains("${") ? null : version;
    }
}
