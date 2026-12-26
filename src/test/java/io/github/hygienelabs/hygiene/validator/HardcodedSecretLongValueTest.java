package io.github.hygienelabs.hygiene.validator;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Path;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

class HardcodedSecretLongValueTest {

    @TempDir
    Path root;

    private final HardcodedSecretValidator validator = new HardcodedSecretValidator();

    // java's regular expressions use the stack for each repetition of a group, unless it is possessive
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "a.py     | token = \"         | a. | a   | \" | 0",
            "a.py     | token = \"         | a. | 1   | \" | 1",
            "A.java   | String password = \" | A_ | A | \" | 0",
            "A.java   | String password = \" | A_ | 1 | \" | 1",
            "a.json   | {\"password\": \"   | 1. | 1   | \"} | 0",
            "a.json   | {\"password\": \"   | 1. | a   | \"} | 1",
            "a.json   | {\"password\": \"   | A/ | a   | \"} | 0",
            "a.json   | {\"password\": \"   | A/ | a1  | \"} | 1"
    })
    void veryLongValuesDoNotOverflowTheStack(String file, String start, String part, String last, String end,
                                             int expected) throws Exception {
        write(root, file, start + part.repeat(100_000) + last + end + "\n");

        assertThat(validator.validate(context(root))).hasSize(expected)
                .allSatisfy(f -> assertThat(f.ruleId()).isEqualTo("HM-SEC-001"));
    }
}
