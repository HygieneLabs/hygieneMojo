package io.github.hygienelabs.hygiene.model;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HygieneConfigurationTest {

    @Test
    void defaults() {
        HygieneConfiguration cfg = new HygieneConfiguration();

        assertThat(cfg.getTodoThreshold()).isEqualTo(20);
        assertThat(cfg.getSuppressWarningsLimit()).isNull();
        assertThat(cfg.getNoSonarLimit()).isNull();
        assertThat(cfg.getDisabledTestsLimit()).isNull();
        assertThat(cfg.isValidateCommits()).isFalse();
        assertThat(cfg.getCommitCheckCount()).isEqualTo(20);
        assertThat(cfg.getAllowedCommitTypes()).isEmpty();
        assertThat(cfg.isEntropyDetection()).isTrue();
        assertThat(cfg.getEntropyThreshold()).isEqualTo(4.5);
        assertThat(cfg.getReadmeCandidates()).isEmpty();
    }

    @Test
    void nullListsBecomeEmpty() {
        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setAdditionalScannedExtensions(null);
        cfg.setAllowedCommitTypes(null);

        assertThat(cfg.getAdditionalScannedExtensions()).isEmpty();
        assertThat(cfg.getAllowedCommitTypes()).isEmpty();
    }

    @Test
    void settersCopyInput() {
        List<String> input = new ArrayList<>(List.of(".tf"));
        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setAdditionalScannedExtensions(input);
        input.add(".sh");

        assertThat(cfg.getAdditionalScannedExtensions()).containsExactly(".tf");
    }

    @Test
    void gettersAreUnmodifiable() {
        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setAllowedCommitTypes(List.of("feat"));

        assertThatThrownBy(() -> cfg.getAllowedCommitTypes().add("x"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void invalidNumbersAreRejected() {
        HygieneConfiguration cfg = new HygieneConfiguration();

        assertThatThrownBy(() -> cfg.setCommitCheckCount(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cfg.setEntropyThreshold(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cfg.setEntropyThreshold(Double.NaN)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sourceSuppressionLimitsAcceptZeroAndRejectNegativeValues() {
        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setSuppressWarningsLimit(0);
        cfg.setNoSonarLimit(4);
        cfg.setDisabledTestsLimit(2);

        assertThat(cfg.getSuppressWarningsLimit()).isZero();
        assertThat(cfg.getNoSonarLimit()).isEqualTo(4);
        assertThat(cfg.getDisabledTestsLimit()).isEqualTo(2);

        assertThatThrownBy(() -> cfg.setSuppressWarningsLimit(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cfg.setNoSonarLimit(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cfg.setDisabledTestsLimit(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void disabledRulesAreNormalized() {
        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setDisabledRules(Arrays.asList(" hm-sec-002", "ACME-1", "", null));
        assertThat(cfg.getDisabledRules()).containsExactly("ACME-1", "HM-SEC-002");

        cfg.setDisabledRules(null);
        assertThat(cfg.getDisabledRules()).isEmpty();
    }

    @Test
    void mergeAddsToDefaults() {
        assertThat(HygieneConfiguration.merge(Set.of(".java"), List.of(".tf"))).containsExactlyInAnyOrder(".java", ".tf");
        assertThat(HygieneConfiguration.merge(Set.of(".java"), List.of())).containsExactly(".java");
        assertThat(HygieneConfiguration.merge(Set.of(".java"), null)).containsExactly(".java");
    }

    @Test
    void overrideReplacesDefaultsOnlyWhenNonEmpty() {
        List<String> defaults = List.of("README.md");

        assertThat(HygieneConfiguration.overrideOrDefault(defaults, List.of("DOCS.adoc"))).containsExactly("DOCS.adoc");
        assertThat(HygieneConfiguration.overrideOrDefault(defaults, List.of())).isSameAs(defaults);
        assertThat(HygieneConfiguration.overrideOrDefault(defaults, null)).isSameAs(defaults);
    }

    @Test
    void migrationPathIsCleanedUp() {
        HygieneConfiguration cfg = new HygieneConfiguration();
        assertThat(cfg.getMigrationPath()).isEqualTo("db/migration");

        cfg.setMigrationPath("/sql\\migrations/ ");
        assertThat(cfg.getMigrationPath()).isEqualTo("sql/migrations");
        assertThatThrownBy(() -> cfg.setMigrationPath("/")).isInstanceOf(IllegalArgumentException.class);
    }
}
