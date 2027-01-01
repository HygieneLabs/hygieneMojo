package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginManagement;
import org.codehaus.plexus.util.xml.Xpp3Dom;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class JavaVersionConsistencyValidator implements HygieneValidator {

    private static final String RULE_ID = "HM-BLD-001";
    private static final String COMPILER_PLUGIN = "org.apache.maven.plugins:maven-compiler-plugin";
    private static final String PROP_JAVA = "java.version";
    private static final Pattern FIRST_NUMBER = Pattern.compile("(\\d+)");
    private static final Pattern ARG_LINE = Pattern.compile(
            "^ARG\\s+([A-Za-z_][A-Za-z0-9_]*)=([\"']?)(\\S+?)\\2$", Pattern.CASE_INSENSITIVE);
    // a tag such as 17-jre or 21-alpine starts with the version. alpine3.19 and ol8-java17 do not, and their numbers
    // are not the Java version.
    private static final Pattern JAVA_IN_TAG = Pattern.compile("(?:open-)?(?:jdk|jre)?-?(\\d{1,2})(?!\\d)");
    // Red Hat images name the version in the image, as in ubi9/openjdk-17-runtime:1.20, where the tag is only the
    // version of the image itself
    private static final Pattern JAVA_IN_NAME = Pattern.compile("(?:openjdk|(?:^|[/._-])java)-?(\\d{1,2})(?!\\d)");
    // a tag such as 17-jre or 21-alpine only means a Java version on an image that is a JDK or a JRE
    private static final Set<String> JAVA_IMAGE_MARKERS = Set.of(
            "jdk", "jre", "openjdk", "temurin", "corretto", "zulu", "liberica", "semeru", "graalvm", "distroless/java");

    @Override
    public List<Finding> validate(ValidationContext context) {
        Properties props = context.getProject().getProperties();
        if (props == null) {
            return List.of();
        }

        Plugin compiler = context.getProject().getPlugin(COMPILER_PLUGIN);
        Xpp3Dom config = compiler != null && compiler.getConfiguration() instanceof Xpp3Dom dom ? dom : null;
        CompilerVersion source = compilerVersion(config, props, "source");
        CompilerVersion target = compilerVersion(config, props, "target");
        CompilerVersion release = compilerVersion(config, props, "release");
        String java = normalize(props.getProperty(PROP_JAVA));

        List<Finding> findings = new ArrayList<>();

        if (source == null && target == null && release == null && java == null) {
            PluginManagement management = context.getProject().getPluginManagement();
            Plugin managed = management == null ? null : management.getPluginsAsMap().get(COMPILER_PLUGIN);
            if (hasVersion(compiler) || hasVersion(managed)) {
                return List.of();
            }
            findings.add(Finding.of(
                    Severity.INFO,
                    getClass().getSimpleName(),
                    "No Java version properties or compiler plugin versions found in pom.xml."
                            + " Consider declaring <maven.compiler.release>21</maven.compiler.release>"
                            + " (or source/target) to ensure consistent bytecode across environments.",
                    RULE_ID, PomLocations.pom(context)
            ));
            return List.copyOf(findings);
        }

        CompilerVersion javaVersion = java == null ? null : new CompilerVersion(PROP_JAVA, java);
        List<VersionPair> pairs = List.of(
                new VersionPair(source, target,
                        " — these must match to produce consistent bytecode."),
                new VersionPair(javaVersion, source,
                        " — align these to avoid unexpected bytecode version."),
                new VersionPair(javaVersion, target,
                        " — align these to avoid unexpected bytecode version."),
                new VersionPair(javaVersion, release,
                        " — align these to avoid unexpected bytecode version."),
                new VersionPair(release, source,
                        " — when using 'release', source and target are redundant."
                                + " Remove them or align values."),
                new VersionPair(release, target,
                        " — when using 'release', source and target are redundant."
                                + " Remove them or align values.")
        );
        for (VersionPair pair : pairs) {
            if (pair.first() != null && pair.second() != null
                    && !pair.first().value().equals(pair.second().value())) {
                findings.add(Finding.of(
                        Severity.WARNING,
                        getClass().getSimpleName(),
                        "Java version mismatch: " + pair.first().description()
                                + " but " + pair.second().description()
                                + pair.advice(),
                        RULE_ID, PomLocations.pom(context)
                ));
            }
        }

        Integer projectJava = majorVersion(release != null ? release.value()
                : target != null ? target.value()
                        : source != null ? source.value()
                                : java);
        for (DockerImage image : dockerImages(context.getProjectRoot())) {
            if (projectJava != null && image.java() < projectJava) {
                findings.add(Finding.of(
                        Severity.WARNING,
                        getClass().getSimpleName(),
                        image.file() + " runs Java " + image.java() + " (" + image.reference()
                                + ") but the project is built for Java " + projectJava
                                + ". An application started from that image will not run.",
                        RULE_ID, FindingLocation.file(image.file())
                ));
            }

        }
        return List.copyOf(findings);
    }

    private record DockerImage(String reference, int java, String file) {
    }

    // the last stage of a Dockerfile is the one that runs, so only its FROM counts
    private static List<DockerImage> dockerImages(File projectRoot) {
        Map<File, String> candidates = new HashMap<>();
        addDockerfiles(candidates, projectRoot, "");
        addDockerfiles(candidates, new File(projectRoot, "src/main/docker"), "src/main/docker/");
        List<DockerImage> images = new ArrayList<>();
        candidates.entrySet().stream().sorted(Map.Entry.comparingByValue()).forEach(entry -> {
            DockerImage image = dockerImage(entry.getKey(), entry.getValue());
            if (image != null) {
                images.add(image);
            }
        });
        return images;
    }

    private static void addDockerfiles(Map<File, String> candidates, File directory, String prefix) {
        File[] files = directory.listFiles((dir, name) -> SecretPatterns.isDockerfile(name));
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isFile()) {
                candidates.put(file, prefix + file.getName());
            }
        }
    }

    private static DockerImage dockerImage(File dockerfile, String display) {
        if (!dockerfile.isFile()) {
            return null;
        }
        Map<String, String> stages = new HashMap<>();
        Map<String, String> buildArgs = new HashMap<>();
        String lastImage = null;
        try {
            for (String line : Files.readAllLines(dockerfile.toPath(), StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                Matcher arg = ARG_LINE.matcher(trimmed);
                if (arg.matches()) {
                    if (lastImage == null) {
                        buildArgs.put(arg.group(1), withBuildArgs(arg.group(3), buildArgs));
                    }
                    continue;
                }
                if (!trimmed.regionMatches(true, 0, "FROM ", 0, 5)) {
                    continue;
                }
                String[] tokens = trimmed.split("\\s+");
                String image = null;
                String stageName = null;
                for (int i = 1; i < tokens.length; i++) {
                    if (tokens[i].startsWith("--")) {
                        continue; // FROM --platform=linux/amd64 image
                    }
                    if ("AS".equalsIgnoreCase(tokens[i]) && i + 1 < tokens.length) {
                        stageName = tokens[i + 1];
                        break;
                    }
                    if (image == null) {
                        image = tokens[i];
                    }
                }
                if (image == null) {
                    continue;
                }
                image = withBuildArgs(image, buildArgs);
                // a stage that starts from an earlier one names it, so the earlier image is the one that runs
                String resolved = stages.getOrDefault(image, image);
                if (stageName != null) {
                    stages.put(stageName, resolved);
                }
                lastImage = resolved;
            }
        } catch (IOException e) {
            return null;
        }
        if (lastImage == null) {
            return null;
        }
        DockerImage image = javaImage(lastImage);
        return image == null ? null : new DockerImage(image.reference(), image.java(), display);
    }

    private static String withBuildArgs(String value, Map<String, String> buildArgs) {
        String resolved = value;
        for (Map.Entry<String, String> buildArg : buildArgs.entrySet()) {
            resolved = resolved.replace("${" + buildArg.getKey() + "}", buildArg.getValue())
                    .replaceAll(
                            "\\$" + Pattern.quote(buildArg.getKey()) + "(?![A-Za-z0-9_])",
                            Matcher.quoteReplacement(buildArg.getValue()));
        }
        return resolved;
    }

    // eclipse-temurin:17-jre, amazoncorretto:21-alpine and openjdk:11 name the version at the start of the tag, and
    // ubi9/openjdk-17-runtime:1.20 names it in the image, so the tag is left alone there. An image that is not a JDK,
    // a tag without a version at its start, and a digest after @ are left alone.
    private static DockerImage javaImage(String from) {
        String reference = from.split("@")[0];
        // a colon before the last slash belongs to the registry, as in localhost:5000/openjdk-17-runtime
        int colon = reference.lastIndexOf(':');
        boolean hasTag = colon > reference.lastIndexOf('/');
        if (hasTag && colon == reference.length() - 1) {
            return null;
        }
        String image = (hasTag ? reference.substring(0, colon) : reference).toLowerCase(Locale.ROOT);
        if (JAVA_IMAGE_MARKERS.stream().noneMatch(image::contains)) {
            return null;
        }
        Matcher inName = JAVA_IN_NAME.matcher(image);
        if (inName.find()) {
            return new DockerImage(reference, Integer.parseInt(inName.group(1)), null);
        }
        if (!hasTag) {
            return null;
        }
        Matcher matcher = JAVA_IN_TAG.matcher(reference.substring(colon + 1));
        if (!matcher.lookingAt()) {
            return null;
        }
        return new DockerImage(reference, Integer.parseInt(matcher.group(1)), null);
    }

    private static Integer majorVersion(String value) {
        if (value == null) {
            return null;
        }
        Matcher matcher = FIRST_NUMBER.matcher(value.trim());
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : null;
    }

    private record VersionPair(CompilerVersion first, CompilerVersion second, String advice) {
    }

    private static CompilerVersion compilerVersion(Xpp3Dom config, Properties props, String name) {
        String value = configuredVersion(config, name);
        if (value != null) {
            return new CompilerVersion("maven-compiler-plugin." + name, value);
        }
        String property = "maven.compiler." + name;
        value = normalize(props.getProperty(property));
        return value == null ? null : new CompilerVersion(property, value);
    }

    private static String configuredVersion(Object config, String name) {
        Xpp3Dom parameter = config instanceof Xpp3Dom dom ? dom.getChild(name) : null;
        return normalize(parameter == null ? null : parameter.getValue());
    }

    private static boolean hasVersion(Plugin plugin) {
        return plugin != null && (hasVersion(plugin.getConfiguration())
                || plugin.getExecutions().stream().anyMatch(execution -> hasVersion(execution.getConfiguration())));
    }

    private static boolean hasVersion(Object config) {
        return configuredVersion(config, "release") != null
                || configuredVersion(config, "source") != null
                || configuredVersion(config, "target") != null;
    }

    private record CompilerVersion(String origin, String value) {
        String description() {
            return origin + "=" + value;
        }
    }

    private static String normalize(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String trimmed = raw.trim();
        // old-style naming: 1.8 -> 8
        if (trimmed.startsWith("1.") && trimmed.length() > 2) {
            return trimmed.substring(2);
        }
        return trimmed;
    }
}
