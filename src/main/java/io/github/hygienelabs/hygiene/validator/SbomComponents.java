package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.json.JsonReader;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// the libraries that an SBOM names
final class SbomComponents {

    private static final Pattern MAVEN_PURL = Pattern.compile("pkg:maven/([^/@?#]+)/([^/@?#]+)(?:@([^?#]+))?.*");

    // group:artifact to its versions, an empty one when the SBOM doesn't say
    private final Map<String, Set<String>> versions = new HashMap<>();

    private SbomComponents() {}

    // empty when it is no CycloneDX file. throws IllegalStateException when it is no JSON
    static Optional<SbomComponents> read(String json) {
        Map<String, Object> sbom = JsonReader.parseObject(json);
        if (!"CycloneDX".equals(sbom.get("bomFormat")) && !(sbom.get("components") instanceof List)) {
            return Optional.empty();
        }
        SbomComponents components = new SbomComponents();
        components.addAll(sbom.get("components"));
        if (sbom.get("metadata") instanceof Map<?, ?> metadata && metadata.get("component") instanceof Map<?, ?> project) {
            components.addAll(project.get("components"));
        }
        return Optional.of(components);
    }

    // empty when the SBOM doesn't name the library
    Set<String> versions(String name) {
        return versions.getOrDefault(name, Set.of());
    }

    private void addAll(Object components) {
        if (!(components instanceof List<?> list)) return;
        for (Object entry : list) {
            if (!(entry instanceof Map<?, ?> component)) continue;
            add(component);
            // a component can contain others, for example a jar with libraries inside
            addAll(component.get("components"));
        }
    }

    private void add(Map<?, ?> component) {
        if (component.get("purl") instanceof String purl) {
            Matcher maven = MAVEN_PURL.matcher(purl);
            if (maven.matches()) add(decode(maven.group(1)), decode(maven.group(2)), decode(maven.group(3)));
        }
        if (component.get("group") instanceof String group && component.get("name") instanceof String name) {
            add(group, name, component.get("version") instanceof String version ? version : "");
        }
    }

    private void add(String group, String artifact, String version) {
        versions.computeIfAbsent(group + ":" + artifact, name -> new TreeSet<>()).add(version);
    }

    private static String decode(String text) {
        if (text == null) return "";
        try {
            // a plus is a plus in a purl, the decoder is made for forms and would turn it into a space
            return URLDecoder.decode(text.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return text;
        }
    }
}
