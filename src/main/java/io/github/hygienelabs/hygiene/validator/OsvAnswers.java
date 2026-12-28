package io.github.hygienelabs.hygiene.validator;

import org.apache.maven.project.MavenProject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;

// what osv answered, kept for the rest of the build so that every module doesn't ask for the same packages again
final class OsvAnswers {

    private static final String KEY = OsvAnswers.class.getName();

    interface Lookup {
        Map<OsvClient.Package, List<OsvClient.Vuln>> query(List<OsvClient.Package> packages)
                throws IOException, InterruptedException;
    }

    private OsvAnswers() {}

    // a module can load the plugin with its own class loader, so only jdk types are kept on the root project:
    // per package, a future with its vulnerabilities as {id, cve, summary, severity, fixedVersion}
    @SuppressWarnings("unchecked")
    static ConcurrentMap<String, CompletableFuture<List<String[]>>> of(MavenProject root) {
        synchronized (root) {
            Object answers = root.getContextValue(KEY);
            if (answers == null) {
                answers = new ConcurrentHashMap<String, CompletableFuture<List<String[]>>>();
                root.setContextValue(KEY, answers);
            }
            return (ConcurrentMap<String, CompletableFuture<List<String[]>>>) answers;
        }
    }

    // only packages with vulnerabilities are in the result, like OsvClient.query
    static Map<OsvClient.Package, List<OsvClient.Vuln>> get(ConcurrentMap<String, CompletableFuture<List<String[]>>> answers,
                                                           String baseUrl, List<OsvClient.Package> packages, Lookup lookup)
            throws IOException, InterruptedException {
        // with mvn -T several modules ask at the same time: the first one asks osv, the others wait for its answer
        Map<OsvClient.Package, CompletableFuture<List<String[]>>> all = new LinkedHashMap<>();
        Map<OsvClient.Package, CompletableFuture<List<String[]>>> mine = new LinkedHashMap<>();
        for (OsvClient.Package pkg : packages) {
            CompletableFuture<List<String[]>> created = new CompletableFuture<>();
            CompletableFuture<List<String[]>> existing = answers.putIfAbsent(key(baseUrl, pkg), created);
            all.put(pkg, existing != null ? existing : created);
            if (existing == null) mine.put(pkg, created);
        }

        // what this module asked for itself, used here even when it isn't kept for the others
        Map<OsvClient.Package, List<OsvClient.Vuln>> own = new LinkedHashMap<>();
        if (!mine.isEmpty()) {
            try {
                Map<OsvClient.Package, List<OsvClient.Vuln>> found = lookup.query(List.copyOf(mine.keySet()));
                mine.forEach((pkg, answer) -> {
                    List<OsvClient.Vuln> vulns = found.getOrDefault(pkg, List.of());
                    own.put(pkg, vulns);
                    if (vulns.stream().anyMatch(v -> OsvClient.NOT_LOADED.equals(v.severity()))) {
                        // the details of a vulnerability are missing, it may be critical, so the next module asks again
                        answers.remove(key(baseUrl, pkg), answer);
                        answer.completeExceptionally(new IOException("details of a vulnerability could not be loaded"));
                    } else {
                        answer.complete(encode(vulns));
                    }
                });
            } catch (IOException | InterruptedException | RuntimeException e) {
                // a failed request is not kept, the next module asks again
                mine.forEach((pkg, answer) -> {
                    answers.remove(key(baseUrl, pkg), answer);
                    answer.completeExceptionally(e);
                });
                throw e;
            }
        }

        Map<OsvClient.Package, List<OsvClient.Vuln>> result = new LinkedHashMap<>();
        List<OsvClient.Package> failedElsewhere = new ArrayList<>();
        for (Map.Entry<OsvClient.Package, CompletableFuture<List<String[]>>> entry : all.entrySet()) {
            if (own.containsKey(entry.getKey())) {
                if (!own.get(entry.getKey()).isEmpty()) result.put(entry.getKey(), own.get(entry.getKey()));
                continue;
            }
            try {
                List<OsvClient.Vuln> vulns = decode(entry.getValue().get());
                if (!vulns.isEmpty()) result.put(entry.getKey(), vulns);
            } catch (ExecutionException e) {
                // the module that asked first got no answer, so ask again
                failedElsewhere.add(entry.getKey());
            }
        }
        if (!failedElsewhere.isEmpty()) {
            Map<OsvClient.Package, List<OsvClient.Vuln>> retried = get(answers, baseUrl, failedElsewhere, lookup);
            Map<OsvClient.Package, List<OsvClient.Vuln>> ordered = new LinkedHashMap<>();
            for (OsvClient.Package pkg : packages) {
                List<OsvClient.Vuln> vulns = result.containsKey(pkg) ? result.get(pkg) : retried.get(pkg);
                if (vulns != null) ordered.put(pkg, vulns);
            }
            return ordered;
        }
        return result;
    }

    private static String key(String baseUrl, OsvClient.Package pkg) {
        return baseUrl + " " + pkg.name() + ":" + pkg.version();
    }

    private static List<String[]> encode(List<OsvClient.Vuln> vulns) {
        return vulns.stream().map(v -> new String[]{v.id(), v.cve(), v.summary(), v.severity(), v.fixedVersion()}).toList();
    }

    private static List<OsvClient.Vuln> decode(List<String[]> vulns) {
        return vulns.stream().map(v -> new OsvClient.Vuln(v[0], v[1], v[2], v[3], v.length > 4 ? v[4] : null)).toList();
    }
}
