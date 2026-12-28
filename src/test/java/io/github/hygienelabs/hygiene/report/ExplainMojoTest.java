package io.github.hygienelabs.hygiene.report;

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExplainMojoTest {
    private final ExplainMojo mojo = new ExplainMojo();
    private final List<String> messages = new ArrayList<>();

    ExplainMojoTest() {
        mojo.setLog(new SystemStreamLog() {
            @Override
            public void info(CharSequence content) {
                messages.add(content.toString());
            }
        });
    }

    @Test
    void listsAllBuiltInRulesInIdOrder() throws MojoExecutionException {
        mojo.execute();
        List<String> expected = SarifReportWriter.RULES.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> entry.getKey() + " [" + entry.getValue().defaultSeverity() + "] "
                        + entry.getValue().name() + " - " + entry.getValue().description())
                .toList();
        assertThat(messages).containsExactlyElementsOf(expected);
        assertThat(messages).contains("HM-SEC-002 [WARNING] HighEntropyString - High-entropy string, possible secret");
    }

    @Test
    void acceptsLowercaseAndPrintsTheOriginalMarkdown() throws Exception {
        setRule("hm-sec-002");
        mojo.execute();
        assertThat(messages).containsExactly(Files.readString(Path.of("docs/rules/HM-SEC-002.md")));
    }

    @Test
    void everyCatalogRuleHasItsBundledPage() throws Exception {
        for (String id : SarifReportWriter.RULES.keySet()) {
            messages.clear();
            setRule(id);
            mojo.execute();
            assertThat(messages).containsExactly(Files.readString(Path.of("docs/rules", id + ".md")));
        }
    }

    @Test
    void unknownRuleFailsWithListingHintAndCannotReadOtherResources() throws Exception {
        for (String id : List.of("HM-UNKNOWN", "../META-INF/maven/plugin", "HM-SEC-002.md")) {
            setRule(id);
            assertThatThrownBy(mojo::execute)
                    .isInstanceOf(MojoExecutionException.class)
                    .hasMessageContaining("Run hygiene:explain without -Dhygiene.rule");
        }
        assertThat(messages).isEmpty();
    }

    private void setRule(String value) throws Exception {
        Field field = ExplainMojo.class.getDeclaredField("rule");
        field.setAccessible(true);
        field.set(mojo, value);
    }
}
