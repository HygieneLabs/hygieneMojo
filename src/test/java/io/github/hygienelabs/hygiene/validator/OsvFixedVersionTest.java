package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.json.JsonReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class OsvFixedVersionTest {

    private static final String MULTIPLE = """
            [{"type":"ECOSYSTEM","events":[
              {"fixed":"2.15.0"},{"introduced":"2.13.0"},
              {"fixed":"2.12.2"},{"introduced":"0"}
            ]}]
            """;

    private static String find(String ranges, String current) {
        return findEntry("""
                {"package":{"ecosystem":"Maven","name":"a:b"},"ranges":%s}
                """.formatted(ranges), current);
    }

    private static String findEntry(String entries, String current) {
        Object affected = JsonReader.parseObject("{\"affected\":[" + entries + "]}").get("affected");
        return OsvFixedVersion.find(affected, new OsvClient.Package("a:b", current));
    }

    @ParameterizedTest
    @CsvSource({"2.11.0,2.12.2", "2.12,2.12.2", "2.14.1,2.15.0", "2.13.0,2.15.0",
            "2.12.2,", "2.12.3,", "2.15,", "3.0,", "0-SNAPSHOT,2.12.2"})
    void selectsTheContainingIntervalInMavenOrder(String current, String expected) {
        assertThat(find(MULTIPLE, current)).isEqualTo(expected);
    }

    @Test
    void mavenNumericAndQualifierOrdering() {
        assertThat(find("""
                [{"type":"ECOSYSTEM","events":[{"introduced":"2.9"},{"fixed":"2.10"}]}]
                """, "2.9.9")).isEqualTo("2.10");
        assertThat(find("""
                [{"type":"ECOSYSTEM","events":[{"introduced":"1.0-beta"},{"fixed":"1.0"}]}]
                """, "1.0-rc2")).isEqualTo("1.0");
    }

    @Test
    void onlyTheExactMavenPackageIsConsidered() {
        assertThat(findEntry("""
                {"package":{"ecosystem":"Maven","name":"a:other"},
                 "ranges":[{"type":"ECOSYSTEM","events":[{"introduced":"0"},{"fixed":"99"}]}]},
                {"package":{"ecosystem":"npm","name":"a:b"},
                 "ranges":[{"type":"ECOSYSTEM","events":[{"introduced":"0"},{"fixed":"77"}]}]},
                {"package":{"ecosystem":"Maven","name":"a:b"},"ranges":%s}
                """.formatted(MULTIPLE), "2.11")).isEqualTo("2.12.2");
        assertThat(findEntry("""
                {"package":{"ecosystem":"npm","name":"a:b"},"ranges":%s}
                """.formatted(MULTIPLE), "2.11")).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[{\"type\":\"ECOSYSTEM\",\"events\":[{\"introduced\":\"0\"}]}]",
            "[{\"type\":\"ECOSYSTEM\",\"events\":[{\"introduced\":\"0\"},{\"last_affected\":\"2\"}]}]",
            "[{\"type\":\"ECOSYSTEM\",\"events\":[{\"introduced\":\"0\"},{\"limit\":\"2\"}]}]",
            "[{\"type\":\"ECOSYSTEM\",\"events\":[{\"introduced\":\"0\"},{\"fixed\":\"2\"},{\"limit\":\"1.5\"}]}]",
            "[{\"type\":\"ECOSYSTEM\",\"events\":[{\"fixed\":\"2\"}]}]",
            "[{\"type\":\"ECOSYSTEM\",\"events\":[{\"introduced\":\"0\",\"fixed\":\"2\"}]}]",
            "[{\"type\":\"ECOSYSTEM\",\"events\":[{\"introduced\":\"0\"},{\"introduced\":\"1\"},{\"fixed\":\"2\"}]}]",
            "[{\"type\":\"ECOSYSTEM\",\"events\":[{\"introduced\":\"0\"},{\"fixed\":\"2\"},{\"last_affected\":\"3\"}]}]",
            "[{\"type\":\"ECOSYSTEM\",\"events\":[{\"introduced\":\"0\"},{\"fixed\":\"2\\nunsafe\"}]}]",
            "[{\"type\":\"ECOSYSTEM\",\"events\":[{\"introduced\":\"0\"},{\"fixed\":42}]}]",
            "[{\"type\":\"ECOSYSTEM\",\"events\":[{\"introduced\":\"0\"},{\"unexpected\":\"2\"}]}]",
            "[{\"type\":\"ECOSYSTEM\",\"events\":[{\"limit\":\"*\"}]}]",
            "[{\"type\":\"ECOSYSTEM\",\"events\":[{\"introduced\":\"2\"},{\"fixed\":\"2\"}]}]",
            "[{\"type\":\"ECOSYSTEM\",\"events\":[{\"introduced\":\"0\"},{\"limit\":42}]}]",
            "[{\"type\":\"GIT\",\"events\":[{\"introduced\":\"0\"},{\"fixed\":\"abc123\"}]}]",
            "[{\"type\":\"SEMVER\",\"events\":[{\"introduced\":\"0\"},{\"fixed\":\"2\"}]}]",
            "[{\"type\":\"ECOSYSTEM\"}]", "[]", "null"
    })
    void noHintForMissingUnknownOrMalformedFix(String ranges) {
        assertThat(find(ranges, "1")).isNull();
    }

    @Test
    void respectsExplicitVersionsAndConflictingRanges() {
        assertThat(findEntry("""
                {"package":{"ecosystem":"Maven","name":"a:b"},"versions":["2.12.2"],"ranges":%s}
                """.formatted(MULTIPLE), "2.11")).isNull();
        assertThat(findEntry("""
                {"package":{"ecosystem":"Maven","name":"a:b"},"versions":["2.11"]},
                {"package":{"ecosystem":"Maven","name":"a:b"},"ranges":%s}
                """.formatted(MULTIPLE), "2.11")).isNull();
        assertThat(find("""
                [{"type":"ECOSYSTEM","events":[{"introduced":"0"},{"fixed":"2"}]},
                 {"type":"ECOSYSTEM","events":[{"introduced":"1"},{"fixed":"3"}]}]
                """, "1.5")).isEqualTo("3");
        assertThat(find("""
                [{"type":"ECOSYSTEM","events":[{"introduced":"0"},{"fixed":"2"}]},
                 {"type":"ECOSYSTEM","events":[{"introduced":"1"}]}]
                """, "1.5")).isNull();
        assertThat(find("""
                [{"type":"ECOSYSTEM","events":[{"introduced":"0"},{"fixed":"2"}]},
                 {"type":"ECOSYSTEM","events":[{"introduced":"2"},{"fixed":"3"}]}]
                """, "1.5")).isNull();
    }

    @Test
    void limitsBoundScopeButNeverInventAFix() {
        assertThat(find("""
                [{"type":"ECOSYSTEM","events":[{"introduced":"0"},{"fixed":"2"},{"limit":"1.5"},{"limit":"3"}]}]
                """, "1.9")).isEqualTo("2");
        assertThat(find("""
                [{"type":"ECOSYSTEM","events":[{"introduced":"0"},{"fixed":"2"},{"limit":"1.5"},{"limit":"*"}]}]
                """, "1.9")).isEqualTo("2");
        assertThat(find("""
                [{"type":"ECOSYSTEM","events":[{"introduced":"0"},{"fixed":"2"},{"limit":"1.5"}]}]
                """, "1.6")).isNull();
    }

    @Test
    void toleratesNoAdvisoryAndUnusableVersion() {
        assertThat(OsvFixedVersion.find(null, new OsvClient.Package("a:b", "1"))).isNull();
        assertThat(find(MULTIPLE, "1".repeat(129))).isNull();
        assertThat(findEntry("{\"package\":{\"ecosystem\":\"Maven\",\"name\":\"a:b\"}}", "1")).isNull();
    }
}
