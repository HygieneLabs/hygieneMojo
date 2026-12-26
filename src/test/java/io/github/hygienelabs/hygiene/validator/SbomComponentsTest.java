package io.github.hygienelabs.hygiene.validator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SbomComponentsTest {

    private static SbomComponents components(String components) {
        return SbomComponents.read("{\"bomFormat\":\"CycloneDX\",\"components\":[" + components + "]}").orElseThrow();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', emptyValue = "", value = {
            "{\"purl\":\"pkg:maven/com.example/parser@1.4.0?type=jar\"} | 1.4.0",
            "{\"purl\":\"pkg:maven/com.example/parser@1.4.0%2Bbuild.7#path\"} | 1.4.0+build.7",
            "{\"purl\":\"pkg:maven/com.example/parser@1.4.0+build.7\"} | 1.4.0+build.7",
            "{\"purl\":\"pkg:maven/com.example/parser@1.4%zz\"} | 1.4%zz",
            "{\"purl\":\"pkg:maven/com.example/parser?type=jar\"} | ''",
            "{\"group\":\"com.example\",\"name\":\"parser\",\"version\":\"1.4.0\"} | 1.4.0",
            "{\"group\":\"com.example\",\"name\":\"parser\"} | ''"
    })
    void readsTheCoordinatesOfAComponent(String component, String version) {
        assertThat(components(component).versions("com.example:parser")).containsExactly(version);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1", "{}", "{\"name\":\"parser\"}", "{\"purl\":\"pkg:npm/com.example/parser@1.4.0\"}",
            "{\"purl\":7,\"group\":[],\"name\":null}"})
    void otherComponentsAreNoLibraries(String component) {
        assertThat(components(component).versions("com.example:parser")).isEmpty();
    }

    @Test
    void readsComponentsInsideOfComponents() {
        SbomComponents sbom = SbomComponents.read("""
                {
                  "metadata": { "component": { "name": "demo", "components": [
                    { "group": "com.example", "name": "cache", "version": "2.1.0" } ] } },
                  "components": [ { "name": "client", "components": [
                    { "group": "com.example", "name": "parser", "version": "1.4.0" },
                    { "group": "com.example", "name": "parser", "version": "1.5.0" } ] } ]
                }""").orElseThrow();

        assertThat(sbom.versions("com.example:cache")).containsExactly("2.1.0");
        assertThat(sbom.versions("com.example:parser")).containsExactly("1.4.0", "1.5.0");
    }

    @Test
    void anotherFormatIsNotRead() {
        assertThat(SbomComponents.read("{\"spdxVersion\":\"SPDX-2.3\",\"packages\":[{\"name\":\"parser\"}]}")).isEmpty();
        assertThatThrownBy(() -> SbomComponents.read("not json")).isInstanceOf(IllegalStateException.class);
    }
}
