package io.github.hygienelabs.hygiene.validator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class LicenseNamesTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "The Apache Software License, Version 2.0 | Apache-2.0",
            "Apache License, Version 2.0              | Apache-2.0",
            "Apache License v2.0                      | Apache-2.0",
            "Apache-2.0                               | Apache-2.0",
            "The MIT License                          | MIT",
            "The MIT License (MIT)                    | MIT",
            "MIT Licence                              | MIT",
            "mit                                      | MIT",
            "BSD 3-Clause                             | BSD-3-Clause",
            "BSD 3-clause New License                 | BSD-3-Clause",
            "New BSD License                          | BSD-3-Clause",
            "Eclipse Distribution License - v 1.0     | BSD-3-Clause",
            "The PostgreSQL License                   | PostgreSQL",
            "Eclipse Public License - v 1.0           | EPL-1.0",
            "Eclipse Public License v2.0              | EPL-2.0",
            "EPL 2.0                                  | EPL-2.0",
            "Mozilla Public License, Version 2.0      | MPL-2.0",
            "GNU General Public License, version 2    | GPL-2.0-only",
            "GPL2 w/ CPE                              | GPL-2.0-with-classpath-exception",
            "GNU General Public License (GPL), version 2, with the Classpath exception | GPL-2.0-with-classpath-exception",
            "GNU Lesser General Public License, version 2.1 | LGPL-2.1-only",
            "GNU Library General Public License v2.1 or later | LGPL-2.1-or-later",
            "CC0 1.0 Universal                        | CC0-1.0"
    })
    void commonNamesMapToSpdx(String name, String spdx) {
        assertThat(LicenseNames.normalize(name, null)).isEqualTo(spdx);
        assertThat(LicenseNames.isKnown(spdx)).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
            "https://www.apache.org/licenses/LICENSE-2.0.txt, Apache-2.0",
            "http://www.opensource.org/licenses/mit-license.php, MIT",
            "https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html, LGPL-2.1-only",
            "http://www.gnu.org/licenses/lgpl-3.0.txt, LGPL-3.0-only",
            "https://www.gnu.org/licenses/old-licenses/gpl-2.0.html, GPL-2.0-only",
            "https://www.eclipse.org/legal/epl-v20.html, EPL-2.0"
    })
    void urlIsUsedWhenTheNameSaysNothing(String url, String spdx) {
        assertThat(LicenseNames.normalize("Some License", url)).isEqualTo(spdx);
        assertThat(LicenseNames.normalize(null, url)).isEqualTo(spdx);
    }

    @ParameterizedTest
    @ValueSource(strings = {"BSD License", "LGPL", "Public Domain", "Acme Commercial License"})
    void ambiguousOrUnknownNamesAreKeptAsWritten(String name) {
        assertThat(LicenseNames.normalize("  " + name + " ", null)).isEqualTo(name);
        assertThat(LicenseNames.isKnown(name)).isFalse();
    }

    @Test
    void nothingDeclaredIsNull() {
        assertThat(LicenseNames.normalize(null, null)).isNull();
        assertThat(LicenseNames.normalize(" ", "")).isNull();
        assertThat(LicenseNames.normalize(null, "https://example.com/license")).isEqualTo("https://example.com/license");
    }
}
