package io.github.hygienelabs.hygiene.validator;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

final class LicenseNames {

    private LicenseNames() {}

    private record UrlPattern(String fragment, String spdx) {}

    private static final Set<String> SPDX_IDS = Set.of(
            "Apache-1.1", "Apache-2.0", "MIT", "MIT-0", "BSD-2-Clause", "BSD-3-Clause", "0BSD", "ISC", "PostgreSQL",
            "LGPL-2.1-only", "LGPL-2.1-or-later", "LGPL-3.0-only", "LGPL-3.0-or-later",
            "GPL-2.0-only", "GPL-2.0-or-later", "GPL-3.0-only", "GPL-3.0-or-later",
            "GPL-2.0-with-classpath-exception", "AGPL-3.0-only", "AGPL-3.0-or-later",
            "EPL-1.0", "EPL-2.0", "MPL-1.1", "MPL-2.0", "CDDL-1.0", "CDDL-1.1",
            "CC0-1.0", "CC-BY-4.0", "Unlicense", "BSL-1.0", "UPL-1.0", "Zlib", "WTFPL");

    private static final Map<String, String> SPDX_BY_KEY = SPDX_IDS.stream()
            .collect(Collectors.toUnmodifiableMap(LicenseNames::key, Function.identity()));

    // names without a version ("BSD License", "LGPL") are left out, guessing would be wrong for some of them
    private static final Map<String, String> KNOWN = Map.ofEntries(
            Map.entry("apache software license 2.0", "Apache-2.0"),
            Map.entry("apache license 2.0", "Apache-2.0"),
            Map.entry("apache public license 2.0", "Apache-2.0"),
            Map.entry("apache 2.0", "Apache-2.0"),
            Map.entry("apache 2", "Apache-2.0"),
            Map.entry("asl 2.0", "Apache-2.0"),
            Map.entry("mit license", "MIT"),
            Map.entry("mit license mit", "MIT"),
            Map.entry("bsd 2-clause", "BSD-2-Clause"),
            Map.entry("bsd 2-clause license", "BSD-2-Clause"),
            Map.entry("simplified bsd license", "BSD-2-Clause"),
            Map.entry("bsd 3-clause", "BSD-3-Clause"),
            Map.entry("bsd 3-clause license", "BSD-3-Clause"),
            Map.entry("bsd 3-clause new license", "BSD-3-Clause"),
            Map.entry("3-clause bsd license", "BSD-3-Clause"),
            Map.entry("bsd license 3", "BSD-3-Clause"),
            Map.entry("new bsd license", "BSD-3-Clause"),
            Map.entry("revised bsd license", "BSD-3-Clause"),
            Map.entry("eclipse distribution license 1.0", "BSD-3-Clause"),
            Map.entry("eclipse distribution license - 1.0", "BSD-3-Clause"),
            Map.entry("edl 1.0", "BSD-3-Clause"),
            Map.entry("isc license", "ISC"),
            Map.entry("postgresql license", "PostgreSQL"),
            Map.entry("lgpl 2.1", "LGPL-2.1-only"),
            Map.entry("lgpl-2.1", "LGPL-2.1-only"),
            Map.entry("gnu lesser general public license 2.1", "LGPL-2.1-only"),
            Map.entry("gnu library general public license 2.1 or later", "LGPL-2.1-or-later"),
            Map.entry("lgpl 3.0", "LGPL-3.0-only"),
            Map.entry("lgpl-3.0", "LGPL-3.0-only"),
            Map.entry("gnu lesser general public license 3.0", "LGPL-3.0-only"),
            Map.entry("gpl-2.0", "GPL-2.0-only"),
            Map.entry("gpl 2.0", "GPL-2.0-only"),
            Map.entry("gnu general public license 2", "GPL-2.0-only"),
            Map.entry("gnu general public license 2.0", "GPL-2.0-only"),
            Map.entry("gpl-3.0", "GPL-3.0-only"),
            Map.entry("gpl 3.0", "GPL-3.0-only"),
            Map.entry("gnu general public license 3", "GPL-3.0-only"),
            Map.entry("gnu general public license 3.0", "GPL-3.0-only"),
            Map.entry("gpl2 w/ cpe", "GPL-2.0-with-classpath-exception"),
            Map.entry("gnu general public license 2 with the gnu classpath exception", "GPL-2.0-with-classpath-exception"),
            Map.entry("gnu general public license 2 with the classpath exception", "GPL-2.0-with-classpath-exception"),
            Map.entry("gnu general public license gpl 2 with the classpath exception", "GPL-2.0-with-classpath-exception"),
            Map.entry("agpl-3.0", "AGPL-3.0-only"),
            Map.entry("gnu affero general public license 3", "AGPL-3.0-only"),
            Map.entry("gnu affero general public license 3.0", "AGPL-3.0-only"),
            Map.entry("epl 1.0", "EPL-1.0"),
            Map.entry("eclipse public license 1.0", "EPL-1.0"),
            Map.entry("eclipse public license - 1.0", "EPL-1.0"),
            Map.entry("epl 2.0", "EPL-2.0"),
            Map.entry("eclipse public license 2.0", "EPL-2.0"),
            Map.entry("eclipse public license - 2.0", "EPL-2.0"),
            Map.entry("cddl 1.0", "CDDL-1.0"),
            Map.entry("cddl 1.1", "CDDL-1.1"),
            Map.entry("common development and distribution license 1.0", "CDDL-1.0"),
            Map.entry("mpl 1.1", "MPL-1.1"),
            Map.entry("mozilla public license 1.1", "MPL-1.1"),
            Map.entry("mpl 2.0", "MPL-2.0"),
            Map.entry("mozilla public license 2.0", "MPL-2.0"),
            Map.entry("cc0", "CC0-1.0"),
            Map.entry("cc0 1.0 universal", "CC0-1.0"),
            Map.entry("creative commons attribution 4.0", "CC-BY-4.0"),
            Map.entry("boost software license 1.0", "BSL-1.0"),
            Map.entry("universal permissive license 1.0", "UPL-1.0")
    );

    private static final List<UrlPattern> URL_PATTERNS = List.of(
            new UrlPattern("apache.org/licenses/license-2.0", "Apache-2.0"),
            new UrlPattern("opensource.org/licenses/apache-2.0", "Apache-2.0"),
            new UrlPattern("opensource.org/licenses/mit", "MIT"),
            new UrlPattern("opensource.org/license/mit", "MIT"),
            new UrlPattern("opensource.org/licenses/bsd-2-clause", "BSD-2-Clause"),
            new UrlPattern("opensource.org/licenses/bsd-3-clause", "BSD-3-Clause"),
            new UrlPattern("eclipse.org/org/documents/edl-v10", "BSD-3-Clause"),
            new UrlPattern("gnu.org/licenses/lgpl-2.1", "LGPL-2.1-only"),
            new UrlPattern("gnu.org/licenses/old-licenses/lgpl-2.1", "LGPL-2.1-only"),
            new UrlPattern("gnu.org/licenses/lgpl-3.0", "LGPL-3.0-only"),
            new UrlPattern("gnu.org/licenses/gpl-2.0", "GPL-2.0-only"),
            new UrlPattern("gnu.org/licenses/old-licenses/gpl-2.0", "GPL-2.0-only"),
            new UrlPattern("gnu.org/licenses/gpl-3.0", "GPL-3.0-only"),
            new UrlPattern("gnu.org/licenses/agpl-3.0", "AGPL-3.0-only"),
            new UrlPattern("gnu.org/software/classpath/license", "GPL-2.0-with-classpath-exception"),
            new UrlPattern("eclipse.org/legal/epl-v10", "EPL-1.0"),
            new UrlPattern("eclipse.org/legal/epl-2.0", "EPL-2.0"),
            new UrlPattern("eclipse.org/legal/epl-v20", "EPL-2.0"),
            new UrlPattern("mozilla.org/mpl/2.0", "MPL-2.0"),
            new UrlPattern("mozilla.org/en-us/mpl/2.0", "MPL-2.0"),
            new UrlPattern("creativecommons.org/publicdomain/zero/1.0", "CC0-1.0")
    );

    // spdx id when recognized, otherwise the declared name, null when there is nothing to go on
    static String normalize(String name, String url) {
        if (name != null && !name.isBlank()) {
            String key = key(name);
            String spdx = SPDX_BY_KEY.getOrDefault(key, KNOWN.get(key));
            if (spdx != null) return spdx;
        }
        if (url != null) {
            String lower = url.toLowerCase(Locale.ROOT);
            for (UrlPattern p : URL_PATTERNS) {
                if (lower.contains(p.fragment())) return p.spdx();
            }
        }
        if (name != null && !name.isBlank()) return name.strip();
        return url != null && !url.isBlank() ? url.strip() : null;
    }

    static boolean isKnown(String license) {
        return SPDX_IDS.contains(license);
    }

    // "The Apache License, Version 2.0" and "Apache License v2.0" both become "apache license 2.0"
    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT)
                .replace("licence", "license")
                .replaceAll("[,()\"]", " ")
                .replaceAll("\\bversion\\b", " ")
                .replaceAll("\\bv\\.?\\s*(?=\\d)", " ")
                .replaceAll("\\s+", " ")
                .strip()
                .replaceFirst("^the ", "");
    }
}
