package io.github.hygienelabs.hygiene.validator;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SecretPatternsTest {

    @Test
    void knownProviderTokenInCommentIsReported() {
        assertThat(SecretPatterns.match("App.java", "// old key: AKIA" + "ZZZZZZZZZZZZZZZZ", "", false))
                .isEqualTo("AWS access key ID");
        assertThat(SecretPatterns.match("app.yml", "# ghp_" + "Ab3dEf6hJk1mNp4qRs7tUv9xYz2cFg5jLm8Q", "", false))
                .isEqualTo("GitHub token");
    }

    @Test
    void passwordAssignmentInCommentIsNotReported() {
        assertThat(SecretPatterns.match("App.java", "// the password is hunter2hunter2", "", false))
                .isNull();
    }

    @Test
    void placeholderTokenInCommentIsNotReported() {
        assertThat(SecretPatterns.match("App.java", "// example: AKIA" + "IOSFODNN7EXAMPLE", "", false))
                .isNull();
    }

    @Test
    void bearerWordInCommentIsNotReported() {
        assertThat(SecretPatterns.match(
                        "App.java",
                        "// the assertion's Bearer SubjectConfirmationData element must match",
                        "",
                        false))
                .isNull();
    }
}
