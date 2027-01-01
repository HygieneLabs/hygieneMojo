package io.github.hygienelabs.hygiene.report;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

// collects the findings of all modules, so that one report at the root can show them
public final class ReactorFindings {

    private static final String KEY = ReactorFindings.class.getName();
    private static final String SUMMARY_KEY = KEY + ".summaryWritten";

    private ReactorFindings() {}

    // everything reported so far, in module order. paths are relative to sourceRoot.
    // modules can be built in parallel, so callers hold the lock on root until the report is written
    @SuppressWarnings("unchecked")
    public static List<Finding> add(MavenProject root, int module, List<Finding> findings,
                                    File projectRoot, File sourceRoot) {
        // a module can load the plugin with its own class loader, so only jdk types are shared
        SortedMap<Integer, List<Object[]>> modules = (SortedMap<Integer, List<Object[]>>) root.getContextValue(KEY);
        if (modules == null) {
            modules = new TreeMap<>();
            root.setContextValue(KEY, modules);
        }
        modules.put(module, findings.stream().map(f -> encode(rebase(f, projectRoot, sourceRoot))).toList());
        return modules.values().stream()
                .flatMap(List::stream)
                .map(ReactorFindings::decode)
                // what a parent pom passes on is found again in every module
                .distinct()
                .toList();
    }

    /** One module's part of the job summary: the findings to list, and all new findings of the module. */
    public record SummaryPart(List<Finding> listed, List<Finding> newFindings) {}

    /**
     * The findings of {@code all} that have not been appended to the job summary yet, up to
     * {@code limit} findings for the whole build. Marks them as written on the root module,
     * so each module appends only what is new.
     */
    @SuppressWarnings("unchecked")
    public static SummaryPart markSummaryWritten(MavenProject root, List<Finding> all, int limit) {
        synchronized (root) {
            Set<List<Object>> written = (Set<List<Object>>) root.getContextValue(SUMMARY_KEY);
            if (written == null) {
                written = new LinkedHashSet<>();
                root.setContextValue(SUMMARY_KEY, written);
            }
            int remaining = limit - Math.min(written.size(), limit);
            List<Finding> listed = new ArrayList<>();
            List<Finding> newFindings = new ArrayList<>();
            for (Finding finding : all) {
                if (written.add(Arrays.asList(encode(finding)))) {
                    newFindings.add(finding);
                    if (listed.size() < remaining) {
                        listed.add(finding);
                    }
                }
            }
            return new SummaryPart(listed, newFindings);
        }
    }

    private static Finding rebase(Finding f, File projectRoot, File sourceRoot) {
        FindingLocation loc = f.location() != null ? f.location() : FindingLocation.file("pom.xml");
        Path base = sourceRoot.toPath().toAbsolutePath().normalize();
        Path file = projectRoot.toPath().toAbsolutePath().normalize().resolve(loc.filePath()).normalize();
        String path = base.getRoot().equals(file.getRoot()) ? base.relativize(file).toString() : file.toString();
        return new Finding(f.severity(), f.validatorName(), f.message(), f.ruleId(),
                FindingLocation.range(path, loc.startLine(), loc.endLine()));
    }

    private static Object[] encode(Finding f) {
        return new Object[]{f.severity().name(), f.validatorName(), f.message(), f.ruleId(),
                f.location().filePath(), f.location().startLine(), f.location().endLine()};
    }

    private static Finding decode(Object[] v) {
        return new Finding(Severity.valueOf((String) v[0]), (String) v[1], (String) v[2], (String) v[3],
                FindingLocation.range((String) v[4], (int) v[5], (int) v[6]));
    }
}
