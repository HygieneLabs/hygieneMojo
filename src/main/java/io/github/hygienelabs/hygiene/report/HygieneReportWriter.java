package io.github.hygienelabs.hygiene.report;

import io.github.hygienelabs.hygiene.json.Json;
import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import org.apache.maven.plugin.logging.Log;

import java.io.File;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class HygieneReportWriter {
    public static final String REPORT_FILENAME = "hygiene-report.json";

    private HygieneReportWriter() {}

    public static void write(HygieneReport report, File buildDirectory, Log log) {
        if (!buildDirectory.exists()) {
            buildDirectory.mkdirs();
        }

        File outputFile = new File(buildDirectory, REPORT_FILENAME);

        try (Writer writer = Files.newBufferedWriter(outputFile.toPath(), StandardCharsets.UTF_8)) {
            writer.write(toJson(report));
            String message = "HygieneMojo: report written to " + outputFile.getAbsolutePath();
            if (report.findings().isEmpty()) {
                log.debug(message);
            } else {
                log.info(message);
            }
        } catch (IOException e) {
            log.warn("HygieneMojo: could not write hygiene report — " + e.getMessage());
        }
    }

    static String toJson(HygieneReport report) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");

        sb.append("  \"project\": ").append(Json.quote(
                report.projectGroupId() + ":"
                        + report.projectArtifactId() + ":"
                        + report.projectVersion()))
                .append(",\n");

        sb.append("  \"timestamp\": ").append(Json.quote(report.timestamp().toString())).append(",\n");
        sb.append("  \"passed\": ").append(report.isPassed()).append(",\n");

        sb.append("  \"summary\": {\n");
        sb.append("    \"errors\": ").append(report.errorCount()).append(",\n");
        sb.append("    \"warnings\": ").append(report.warningCount()).append(",\n");
        sb.append("    \"infos\": ").append(report.infoCount()).append("\n");
        sb.append("  },\n");

        sb.append("  \"findings\": [");
        if (report.findings().isEmpty()) {
            sb.append("]");
        } else {
            sb.append("\n");
            for (int i = 0; i < report.findings().size(); i++) {
                Finding f = report.findings().get(i);
                sb.append("    {\n");
                sb.append("      \"severity\": ").append(Json.quote(f.severity().name())).append(",\n");
                sb.append("      \"validator\": ").append(Json.quote(f.validatorName())).append(",\n");
                sb.append("      \"ruleId\": ").append(Json.quote(f.ruleId())).append(",\n");
                sb.append("      \"message\": ").append(Json.quote(f.message()));
                FindingLocation loc = f.location();
                if (loc != null) {
                    sb.append(",\n      \"location\": {\"file\": ").append(Json.quote(loc.filePath()));
                    if (loc.hasRegion()) {
                        sb.append(", \"startLine\": ").append(loc.startLine())
                                .append(", \"endLine\": ").append(loc.endLine());
                    }
                    sb.append("}");
                }
                sb.append("\n    }");
                if (i < report.findings().size() - 1) sb.append(",");
                sb.append("\n");
            }
            sb.append("  ]");
        }

        sb.append("\n}");
        return sb.toString();
    }
}
