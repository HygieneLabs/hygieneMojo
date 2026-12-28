package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.License;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

public final class LicenseComplianceValidator implements HygieneValidator {

    static final String MISSING = "HM-LIC-001";
    static final String DENIED = "HM-LIC-002";
    static final String UNKNOWN = "HM-LIC-003";

    @Override
    public List<Finding> validate(ValidationContext context) {
        HygieneConfiguration cfg = context.getConfiguration();
        if (!cfg.isValidateLicenses()) return List.of();

        Set<String> allowed = normalizeAll(cfg.getAllowedLicenses());
        Set<String> denied = normalizeAll(cfg.getDeniedLicenses());
        LocalRepositoryPoms poms = new LocalRepositoryPoms(context.getLocalRepositoryDir());

        List<Finding> findings = new ArrayList<>();
        for (Dependency dep : context.getProject().getDependencies()) {
            // test dependencies are not distributed, modules of this build carry the project's own license
            if ("test".equalsIgnoreCase(dep.getScope()) || context.isReactorModule(dep)) continue;

            Finding finding = check(context, dep, poms, allowed, denied);
            if (finding != null) findings.add(finding);
        }
        return List.copyOf(findings);
    }

    private Finding check(ValidationContext context, Dependency dep, LocalRepositoryPoms poms,
                          Set<String> allowed, Set<String> denied) {
        String coords = dep.getGroupId() + ":" + dep.getArtifactId() + ":" + dep.getVersion();

        Optional<List<License>> declared = poms.licenses(dep.getGroupId(), dep.getArtifactId(), dep.getVersion());
        if (declared.isEmpty()) {
            return finding(context, dep, Severity.WARNING, UNKNOWN, "License could not be determined: " + coords
                    + " — its POM (or a parent POM) is not in the local repository yet."
                    + " Run the check after dependencies are resolved, for example in the verify phase.");
        }

        // a license may have only a url, so normalize first and split after that: "Apache License 2.0 OR MIT
        // License" has to match the same two entries as a pom that lists the two licenses separately
        List<Declared> declaredLicenses = new ArrayList<>();
        List<String> licenses = new ArrayList<>();
        for (License entry : declared.get()) {
            List<Name> whole = new ArrayList<>();
            List<String> choices = choices(entry.getName());
            // the url of a choice belongs to only one of its licenses
            String url = choices.size() > 1 ? null : entry.getUrl();
            String normalized = LicenseNames.normalize(entry.getName(), url);
            if (normalized != null) {
                addOnce(whole, new Name(normalized, lower(normalized)));
                if (choices.size() <= 1) addOnce(licenses, normalized);
            }
            if (entry.getName() != null && !entry.getName().isBlank()) {
                addOnce(whole, new Name(entry.getName().strip(), lower(entry.getName().strip())));
            }
            List<Name> parts = new ArrayList<>();
            for (String part : choices) {
                String name = LicenseNames.normalize(part, url);
                if (name != null) {
                    addOnce(parts, new Name(name, lower(name)));
                    addOnce(licenses, name);
                }
            }
            if (!whole.isEmpty() || !parts.isEmpty()) {
                declaredLicenses.add(new Declared(List.copyOf(whole), List.copyOf(parts)));
            }
        }
        if (licenses.isEmpty()) {
            return finding(context, dep, Severity.WARNING, MISSING,
                    "No license declared: " + coords + " — neither its POM nor a parent POM has a <licenses> entry.");
        }

        // A whole choice that is denied counts for that choice and not for its parts on their own. Several licenses
        // in a pom mean the user may pick one, so a denied one only matters when no other choice is left.
        List<String> usable = new ArrayList<>();
        for (Declared entry : declaredLicenses) {
            if (entry.whole().stream().anyMatch(n -> denied.contains(n.key()))) {
                continue;
            }
            List<Name> choices = entry.parts().isEmpty() ? entry.whole() : entry.parts();
            for (Name choice : choices) {
                if (!denied.contains(choice.key())) addOnce(usable, choice.display());
            }
            // a whole choice in allowedLicenses allows that choice, its parts on their own stay unlisted
            entry.whole().stream().filter(n -> allowed.contains(n.key()))
                    .forEach(n -> addOnce(usable, n.display()));
        }
        if (usable.isEmpty()) {
            return finding(context, dep, Severity.ERROR, DENIED,
                    "Denied license: " + coords + " is licensed under " + String.join(" or ", licenses) + ".");
        }

        if (!allowed.isEmpty()) {
            if (usable.stream().anyMatch(l -> allowed.contains(lower(l)))) return null;
            return finding(context, dep, Severity.WARNING, UNKNOWN,
                    "License not in the allowed list: " + coords + " is licensed under "
                            + String.join(" or ", usable) + ".");
        }

        if (usable.stream().noneMatch(LicenseNames::isKnown)) {
            return finding(context, dep, Severity.WARNING, UNKNOWN,
                    "Unrecognized license: " + coords + " declares \"" + String.join("\" or \"", usable)
                            + "\" — review it and add that name to allowedLicenses or deniedLicenses.");
        }
        return null;
    }

    private Finding finding(ValidationContext context, Dependency dep, Severity severity,
                            String ruleId, String message) {
        return Finding.of(severity, getClass().getSimpleName(), message, ruleId, PomLocations.of(context, dep, ""));
    }

    /**
     * "Apache-2.0 OR MIT" means the user may pick one of the two, so each part is treated like a separate
     * {@code <license>} entry in the pom. The split happens on the name as written, before normalization, so both
     * full names and SPDX ids work. "AND" and "WITH" mean something else and brackets group the parts, so those
     * names are left alone, and so is "GPL-3.0-or-later", which only contains the word.
     *
     * @see <a href="https://spdx.github.io/spdx-spec/v2.3/SPDX-license-expressions/">SPDX license expressions</a>
     */
    private static List<String> choices(String name) {
        if (name == null || name.isBlank()) {
            return List.of();
        }
        if (!name.contains(" OR ") || name.contains(" AND ") || name.contains(" WITH ")
                || name.indexOf('(') >= 0 || name.indexOf(')') >= 0) {
            return List.of(name);
        }
        List<String> parts = new ArrayList<>();
        for (String part : name.split(" OR ")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                parts.add(trimmed);
            }
        }
        return parts.isEmpty() ? List.of(name) : parts;
    }

    /**
     * The configured lists are kept as they are written. A whole expression such as "Apache-2.0 OR MIT" as one entry
     * therefore means that choice, not its parts, and an empty entry is skipped instead of failing the check.
     */
    private static Set<String> normalizeAll(List<String> names) {
        Set<String> all = new HashSet<>();
        for (String name : names) {
            if (name == null || name.isBlank()) {
                continue;
            }
            all.add(lower(name.strip()));
            String normalized = LicenseNames.normalize(name, null);
            if (normalized != null) {
                all.add(lower(normalized));
            }
        }
        return all;
    }

    // one <license> entry: the name as a whole, and the choices it offers
    private record Declared(List<Name> whole, List<Name> parts) {}

    private record Name(String display, String key) {}

    private static void addOnce(List<Name> names, Name name) {
        if (!names.contains(name)) {
            names.add(name);
        }
    }

    private static void addOnce(List<String> names, String name) {
        if (!names.contains(name)) {
            names.add(name);
        }
    }

    private static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }
}
