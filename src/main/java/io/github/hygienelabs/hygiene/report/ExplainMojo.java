package io.github.hygienelabs.hygiene.report;

import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

/** Explains the built-in rules without inspecting a project or going online. */
@Mojo(name = "explain", requiresProject = false, aggregator = true, threadSafe = true)
public final class ExplainMojo extends AbstractMojo {

    @Parameter(property = "hygiene.rule")
    private String rule;

    @Override
    public void execute() throws MojoExecutionException {
        if (rule == null || rule.isBlank()) {
            SarifReportWriter.RULES.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> {
                        SarifReportWriter.Rule item = entry.getValue();
                        getLog().info(entry.getKey() + " [" + item.defaultSeverity() + "] "
                                + item.name() + " - " + item.description());
                    });
            return;
        }

        String id = rule.strip().toUpperCase(Locale.ROOT);
        if (!SarifReportWriter.isBuiltInRule(id)) {
            throw new MojoExecutionException("Unknown built-in rule. Run hygiene:explain without -Dhygiene.rule to list all rules.");
        }

        // Resolve only catalog IDs, never arbitrary caller-supplied resource paths.
        String resource = "/io/github/hygienelabs/hygiene/rules/" + id + ".md";
        try (InputStream input = ExplainMojo.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new MojoExecutionException("Missing bundled rule page for " + id);
            }
            getLog().info(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new MojoExecutionException("Could not read bundled rule page for " + id, e);
        }
    }
}
