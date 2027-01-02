package io.github.hygienelabs.hygiene.validator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class SecretPatternsTest {

    static Stream<Arguments> providerTokens() {
        return Stream.of(
                Arguments.of("Google API key", "AIza", "aB1_-".repeat(7)),
                Arguments.of("Google OAuth client secret", "GOCSPX-", "a1_-".repeat(7)),
                Arguments.of("HashiCorp Vault service token", "hvs.", "aB12".repeat(6)),
                Arguments.of("SonarQube token", "squ_", "ab12".repeat(10)),
                Arguments.of("SonarQube token", "sqp_", "ab12".repeat(10)),
                Arguments.of("SonarQube token", "sqa_", "ab12".repeat(10)),
                Arguments.of("Grafana service account token", "glsa_", "aB12".repeat(8) + "_1234abcd"),
                Arguments.of("Atlassian API token", "ATATT3xFfGF0", "Ab1_".repeat(42) + "aB1=12AB34CD"),
                Arguments.of("OpenRouter API key", "sk-or-v1-", "ab12".repeat(16)),
                Arguments.of("Groq API key", "gsk_", "aB12".repeat(12)),
                Arguments.of("Groq API key", "gsk_", "aB12".repeat(13)),
                Arguments.of("GitLab runner token", "glrt-", "a1_-".repeat(5)),
                Arguments.of("GitLab runner token", "glrt-t1_", "a1_-".repeat(7) + ".012345abc"),
                Arguments.of("GitLab runner token", "glrt-t2_", "a1_-".repeat(5)),
                Arguments.of("GitLab runner token", "glrt-", "a1_-".repeat(10) + ".01.17abcdefg"),
                Arguments.of("New Relic user key", "NRAK-", "aB1".repeat(9)));
    }

    @ParameterizedTest
    @MethodSource("providerTokens")
    void identifiesTheProviderWithoutReturningTheToken(String label, String prefix, String suffix) {
        assertThat(SecretPatterns.match("app.yml", "# " + prefix + suffix, "", false)).isEqualTo(label);
        assertThat(SecretPatterns.match("app.yml", "# " + prefix + "short", "", false)).isNull();
        assertThat(SecretPatterns.match("app.yml", "# " + prefix + suffix.substring(0, suffix.length() - 1), "", false))
                .isNull();
    }

    @Test
    void atlassianTokenRequiresAHexSuffix() {
        String body = "ATATT3xFfGF0" + "Ab1_".repeat(44);
        assertThat(SecretPatterns.matchToken(body + "aQ==")).isNull();
        assertThat(SecretPatterns.matchToken(body + "=12AB34CZ")).isNull();
    }

    @Test
    void callOnAVariableNamedHvsIsNotAToken() {
        assertThat(SecretPatterns.match("App.java", "hvs.verifyHostnameWithCertificate(host);", "", false)).isNull();
        assertThat(SecretPatterns.match("App.java", "hvs.verifyHostnameWithCertificate (host);", "", false)).isNull();
    }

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

    @Test
    void matchTokenChecksMinimumTwentyCharacterRun() {
        assertThat(SecretPatterns.matchToken("AKIA" + "1".repeat(15))).isNull();
        assertThat(SecretPatterns.matchToken("AKIA" + "1".repeat(16))).isEqualTo("AWS access key ID");
        assertThat(SecretPatterns.matchToken("AKIA" + "1".repeat(15) + "." + "1".repeat(16))).isNull();
    }

    @Test
    void matchTokenHandlesShortLinesAndBearerWithoutLongRun() {
        assertThat(SecretPatterns.matchToken("short line")).isNull();
        assertThat(SecretPatterns.matchToken("Bearer short")).isNull();
        assertThat(SecretPatterns.matchToken("bearer short")).isNull();
        assertThat(SecretPatterns.matchToken("BEARER short")).isNull();
        assertThat(SecretPatterns.matchToken("Bearer " + "a.".repeat(10))).isEqualTo("Bearer token literal");
        assertThat(SecretPatterns.matchToken("bearer " + "a.".repeat(10))).isEqualTo("Bearer token literal");
        assertThat(SecretPatterns.matchToken("BEARER " + "a.".repeat(10))).isEqualTo("Bearer token literal");
    }
}
