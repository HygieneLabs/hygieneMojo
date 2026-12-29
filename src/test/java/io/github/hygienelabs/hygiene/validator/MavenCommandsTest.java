package io.github.hygienelabs.hygiene.validator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class MavenCommandsTest {

    private static List<MavenCommands.Ref> find(String... lines) {
        return MavenCommands.find(List.of(lines));
    }

    @Test
    void findsProfilesAndModulesInFencedBlock() {
        var refs = find("```bash", "mvn test -P fast -pl core,:web", "```");
        assertEquals(List.of(
                new MavenCommands.Ref("profile", "fast", 2),
                new MavenCommands.Ref("module", "core", 2),
                new MavenCommands.Ref("module", ":web", 2)), refs);
    }

    @Test
    void findsInlineCode() {
        var refs = find("Run `mvn verify -Pintegration` first.");
        assertEquals(List.of(new MavenCommands.Ref("profile", "integration", 1)), refs);
    }

    @Test
    void ignoresPlainProse() {
        assertTrue(find("Use mvn -P foo to build.").isEmpty());
    }

    @Test
    void stripsPrefixesAndSkipsOptionalAndPlaceholders() {
        var refs = find("```", "mvn test -P!a,-b,?c,<d>,${e} -pl +core", "```");
        assertEquals(List.of(
                new MavenCommands.Ref("profile", "a", 2),
                new MavenCommands.Ref("profile", "b", 2),
                new MavenCommands.Ref("module", "core", 2)), refs);
    }

    @Test
    void handlesLongOptions() {
        var refs = find("```", "./mvnw test --projects x --activate-profiles y", "```");
        assertEquals(2, refs.size());
    }

    @Test
    void joinsLineContinuations() {
        var refs = find("```", "mvn test \\", "  -pl gone", "```");
        assertEquals(List.of(new MavenCommands.Ref("module", "gone", 3)), refs);
    }

    @Test
    void skipsCommandsWithFileOption() {
        assertTrue(find("```", "mvn -f ../other/pom.xml verify -P release", "```").isEmpty());
    }

    @Test
    void skipsCommandsAfterCd() {
        assertTrue(find("```", "cd x", "mvn test -Pfoo", "```").isEmpty());
    }
}