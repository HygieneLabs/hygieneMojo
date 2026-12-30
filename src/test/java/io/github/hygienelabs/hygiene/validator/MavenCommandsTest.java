package io.github.hygienelabs.hygiene.validator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MavenCommandsTest {

    private static List<String> names(String... lines) {
        return MavenCommands.find(List.of(lines)).stream()
                .map(use -> use.kind() + " " + use.name() + " " + use.line()).toList();
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "`mvn verify -Pit`;                     PROFILE it 1",
            "`./mvnw -P it verify`;                 PROFILE it 1",
            "`mvnw.cmd --activate-profiles=it`;     PROFILE it 1",
            "`.\\mvnw.cmd --activate-profiles it`;  PROFILE it 1",
            "`$ CI=true mvn -P!it test`;            PROFILE it 1",
            "`mvn -P=-it test`;                     PROFILE it 1",
            "`mvn test -pl core`;                   MODULE core 1",
            "`mvn test --projects=:core`;           MODULE :core 1",
            "`mvn test -pl=com.example:core -ff`;   MODULE com.example:core 1",
            "`mvn test \"-Dtest=FooTest#a+b\"`;     TEST FooTest 1",
            "`mvn test -D test=a.b.FooTest`;        TEST a.b.FooTest 1",
            "`mvn verify -Dit.test=FooIT#a`;        TEST FooIT 1",
            "`mvn verify -D it.test=FooIT`;         TEST FooIT 1",
            "`mvn test -Dtest=MyOrderTest`;         TEST MyOrderTest 1",
            "`mvn test -Dtest=ClassNamesTest`;      TEST ClassNamesTest 1",
            "``mvn -Pit verify``;                   PROFILE it 1",
    })
    void readsNames(String line, String expected) {
        assertThat(names(line)).containsExactly(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "mvn -Pit verify, not in code", "`mvn -pl <module>`", "`mvn -P${name}`", "`mvn -P?it`",
            "`mvn -f other/pom.xml -Pit`", "`mvn -Pit --file=x.xml`", "`cd other && mvn -Pit`",
            "`mvn -Dtest=Foo*Test`", "`mvn -Dtest=ATest,BTest`", "`mvn -Dtest=!ATest`", "`mvn -Dtest=...`",
            "`echo mvn -Pit`", "`gradle -Pit`", "`mvn test # -Pit`", "`mvn test > -Pit.log | grep -P x`",
            "`mvn -P`", "`$ `",
    })
    void skipsWhatIsUnclear(String line) {
        assertThat(names(line)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ClassName", "ClassName#methodName", "TestClass", "TestClassName", "TestName", "MyTest", "YourTest",
            "MyTestClass", "SomeClassTest", "com.example.MyTest", "MyIT"
    })
    void skipsNamesThatAreOnlyAnExample(String name) {
        assertThat(names("`mvn test -Dtest=" + name + "`", "`mvn verify -Dit.test=" + name + "`")).isEmpty();
    }

    @Test
    void readsBlocks() {
        assertThat(names("```bash", "mvn verify \\", "  -Pa", "cd web", "mvn -Pb", "```",
                "~~~", "run: mvn -Pc", "```", "~~~", "mvn -Pd", "```", "mvn -Pe"))
                .containsExactly("PROFILE a 2", "PROFILE c 8", "PROFILE e 13");
        assertThat(names("```", "mvn -Pa \\")).containsExactly("PROFILE a 2");
    }
}
