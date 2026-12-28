package io.github.hygienelabs.hygiene.validator;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OsvClientTest {

    private static final OsvClient.Package TEXT = new OsvClient.Package("org.apache.commons:commons-text", "1.9");
    private static final OsvClient.Package LOG4J = new OsvClient.Package("log4j:log4j", "1.2.17");

    private FakeOsv osv;
    private final List<Duration> waits = new ArrayList<>();

    @BeforeEach
    void start() throws IOException {
        osv = new FakeOsv();
    }

    @AfterEach
    void stop() {
        osv.close();
    }

    private OsvClient client() {
        return new OsvClient(osv.url() + "/", 5, waits::add);
    }

    @Test
    void sendsOneBatchWithAllPackages() throws Exception {
        osv.batchResponses.add("{\"results\":[{},{}]}");

        assertThat(client().query(List.of(TEXT, LOG4J))).isEmpty();

        assertThat(osv.batchBodies).containsExactly("{\"queries\":["
                + "{\"package\":{\"name\":\"org.apache.commons:commons-text\",\"ecosystem\":\"Maven\"},\"version\":\"1.9\"},"
                + "{\"package\":{\"name\":\"log4j:log4j\",\"ecosystem\":\"Maven\"},\"version\":\"1.2.17\"}]}");
        assertThat(osv.lookups).isEmpty();
    }

    @Test
    void looksUpDetailsOncePerVulnerability() throws Exception {
        osv.batchResponses.add("{\"results\":[{\"vulns\":[]},{\"vulns\":[{\"id\":\"GHSA-1\",\"modified\":\"x\"}]},"
                + "{\"vulns\":[{\"id\":\"GHSA-1\"}]}]}");
        osv.vulns.put("GHSA-1", "{\"id\":\"GHSA-1\",\"summary\":\"bad\",\"aliases\":[\"OTHER-1\",\"CVE-2022-1\"],"
                + "\"severity\":[{\"type\":\"CVSS_V3\",\"score\":\"CVSS:3.1/AV:N\"}],"
                + "\"database_specific\":{\"severity\":\"Critical\"}}");
        OsvClient.Package other = new OsvClient.Package("log4j:other", "1");

        assertThat(client().query(List.of(TEXT, LOG4J, other)))
                .containsOnlyKeys(LOG4J, other)
                .containsEntry(LOG4J, List.of(new OsvClient.Vuln("GHSA-1", "CVE-2022-1", "bad", "CRITICAL")));
        assertThat(osv.lookups).containsExactly("GHSA-1");
    }

    @Test
    void resolvesOneAdvisorySeparatelyForEachPackageAndVersion() throws Exception {
        osv.batchResponses.add("""
                {"results":[{"vulns":[{"id":"GHSA-test"}]},{"vulns":[{"id":"GHSA-test"}]},
                            {"vulns":[{"id":"GHSA-test"}]}]}
                """);
        osv.vulns.put("GHSA-test", """
                {"affected":[
                   {"package":{"ecosystem":"Maven","name":"a:b"},"ranges":[
                     {"type":"ECOSYSTEM","events":[{"introduced":"0"},{"fixed":"2.12.2"}]},
                     {"type":"ECOSYSTEM","events":[{"introduced":"2.13"},{"fixed":"2.15.0"}]}
                   ]},
                   {"package":{"ecosystem":"Maven","name":"a:c"},"ranges":[
                     {"type":"ECOSYSTEM","events":[{"introduced":"0"},{"fixed":"3.5"}]}
                   ]}
                ]}
                """);
        OsvClient.Package older = new OsvClient.Package("a:b", "2.11.0");
        OsvClient.Package newer = new OsvClient.Package("a:b", "2.14.1");
        OsvClient.Package other = new OsvClient.Package("a:c", "3.1");
        var found = client().query(List.of(older, newer, other));

        assertThat(found.get(older)).extracting(OsvClient.Vuln::fixedVersion).containsExactly("2.12.2");
        assertThat(found.get(newer)).extracting(OsvClient.Vuln::fixedVersion).containsExactly("2.15.0");
        assertThat(found.get(other)).extracting(OsvClient.Vuln::fixedVersion).containsExactly("3.5");
        assertThat(osv.batchBodies).hasSize(1);
        assertThat(osv.lookups).containsExactly("GHSA-test");
    }

    @Test
    void canReadAnEarlierPluginVersionsReactorCache() throws Exception {
        var answers = new ConcurrentHashMap<String, CompletableFuture<List<String[]>>>();
        String baseUrl = "https://example.invalid";
        answers.put(baseUrl + " " + TEXT.name() + ":" + TEXT.version(),
                CompletableFuture.completedFuture(List.<String[]>of(
                        new String[]{"GHSA-test", null, "bad", "HIGH"})));
        assertThat(OsvAnswers.get(answers, baseUrl, List.of(TEXT),
                packages -> { throw new AssertionError("cached advisory should not be fetched again"); }))
                .containsEntry(TEXT, List.of(new OsvClient.Vuln("GHSA-test", null, "bad", "HIGH")));
    }

    @Test
    void ratesAVulnerabilityFromItsCvssVectorWhenTheDatabaseGivesNoWord() throws Exception {
        osv.batchResponses.add("{\"results\":[{\"vulns\":[{\"id\":\"GHSA-test-0001\"}]}]}");
        osv.vulns.put("GHSA-test-0001", "{\"id\":\"GHSA-test-0001\",\"summary\":\"remote code execution\","
                + "\"severity\":[{\"type\":\"CVSS_V3\",\"score\":\"CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H\"}]}");

        assertThat(client().query(List.of(TEXT)).get(TEXT)).extracting(OsvClient.Vuln::severity)
                .containsExactly("CRITICAL");
    }

    @Test
    void theWordFromTheDatabaseWinsOverTheVector() throws Exception {
        osv.batchResponses.add("{\"results\":[{\"vulns\":[{\"id\":\"GHSA-1\"}]}]}");
        osv.vulns.put("GHSA-1", "{\"id\":\"GHSA-1\","
                + "\"severity\":[{\"type\":\"CVSS_V3\",\"score\":\"CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H\"}],"
                + "\"database_specific\":{\"severity\":\"Moderate\"}}");

        assertThat(client().query(List.of(TEXT)).get(TEXT)).extracting(OsvClient.Vuln::severity)
                .containsExactly("MODERATE");
    }

    @Test
    void aMalwareReportStaysMaliciousWithAVector() throws Exception {
        osv.batchResponses.add("{\"results\":[{\"vulns\":[{\"id\":\"MAL-2026-1\"}]}]}");
        osv.vulns.put("MAL-2026-1", "{\"id\":\"MAL-2026-1\","
                + "\"severity\":[{\"type\":\"CVSS_V3\",\"score\":\"CVSS:3.1/AV:N/AC:H/PR:L/UI:R/S:U/C:L/I:L/A:N\"}]}");

        assertThat(client().query(List.of(TEXT)).get(TEXT)).extracting(OsvClient.Vuln::severity)
                .containsExactly(OsvClient.MALICIOUS);
    }

    @Test
    void aCvss4VectorAloneStaysUnknown() throws Exception {
        osv.batchResponses.add("{\"results\":[{\"vulns\":[{\"id\":\"GHSA-1\"}]}]}");
        osv.vulns.put("GHSA-1", "{\"id\":\"GHSA-1\",\"severity\":[{\"type\":\"CVSS_V4\","
                + "\"score\":\"CVSS:4.0/AV:N/AC:L/AT:N/PR:N/UI:N/VC:H/VI:H/VA:H/SC:N/SI:N/SA:N\"}]}");

        assertThat(client().query(List.of(TEXT)).get(TEXT)).extracting(OsvClient.Vuln::severity)
                .containsExactly("UNKNOWN");
    }

    @Test
    void followsPagination() throws Exception {
        osv.batchResponses.add("{\"results\":[{},{\"vulns\":[{\"id\":\"A\"}],\"next_page_token\":\"tok\"}]}");
        osv.batchResponses.add("{\"results\":[{\"vulns\":[{\"id\":\"B\"}]}]}");

        assertThat(client().query(List.of(TEXT, LOG4J)).get(LOG4J))
                .extracting(OsvClient.Vuln::id).containsExactly("A", "B");
        assertThat(osv.batchBodies.get(1)).contains("log4j:log4j", "\"page_token\":\"tok\"")
                .doesNotContain("commons-text");
    }

    @Test
    void keepsTheVulnerabilityWhenItsDetailsAreUnavailable() throws Exception {
        osv.batchResponses.add("{\"results\":[{\"vulns\":[{\"id\":\"GHSA-gone\"}]}]}");

        assertThat(client().query(List.of(TEXT)).get(TEXT))
                .containsExactly(new OsvClient.Vuln("GHSA-gone", null, "", OsvClient.NOT_LOADED));
        assertThat(osv.lookups).containsExactly("GHSA-gone");
        assertThat(waits).isEmpty();
    }

    @Test
    void triesTheDetailsAgainWhenOsvIsBusy() throws Exception {
        osv.batchResponses.add("{\"results\":[{\"vulns\":[{\"id\":\"GHSA-1\"}]}]}");
        osv.vulns.put("GHSA-1", "{\"id\":\"GHSA-1\",\"database_specific\":{\"severity\":\"CRITICAL\"}}");
        osv.lookupStatuses.addAll(List.of(429, 503));
        osv.retryAfter = "2";

        assertThat(client().query(List.of(TEXT)).get(TEXT))
                .containsExactly(new OsvClient.Vuln("GHSA-1", null, "", "CRITICAL"));
        assertThat(osv.lookups).hasSize(3);
        assertThat(waits).containsExactly(Duration.ofSeconds(2), Duration.ofSeconds(2));
    }

    @Test
    void waitsLongerEachTimeWithoutRetryAfter() throws Exception {
        osv.batchResponses.add("{\"results\":[{\"vulns\":[{\"id\":\"GHSA-1\"}]}]}");
        osv.vulns.put("GHSA-1", "{\"id\":\"GHSA-1\",\"database_specific\":{\"severity\":\"HIGH\"}}");
        osv.lookupStatuses.addAll(List.of(500, 502));

        assertThat(client().query(List.of(TEXT)).get(TEXT)).extracting(OsvClient.Vuln::severity).containsExactly("HIGH");
        assertThat(waits).containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(2));
    }

    @Test
    void saysTheSeverityCouldNotBeLoadedWhenOsvStaysBusy() throws Exception {
        osv.batchResponses.add("{\"results\":[{\"vulns\":[{\"id\":\"GHSA-1\"},{\"id\":\"MAL-1\"}]}]}");
        osv.vulns.put("GHSA-1", "{\"id\":\"GHSA-1\",\"database_specific\":{\"severity\":\"CRITICAL\"}}");
        osv.vulns.put("MAL-1", "{\"id\":\"MAL-1\"}");
        osv.lookupStatuses.addAll(List.of(429, 429, 429, 429, 429, 429));

        assertThat(client().query(List.of(TEXT)).get(TEXT)).extracting(OsvClient.Vuln::severity)
                .containsExactly(OsvClient.NOT_LOADED, OsvClient.MALICIOUS);
        assertThat(osv.lookups).containsExactly("GHSA-1", "GHSA-1", "GHSA-1", "MAL-1", "MAL-1", "MAL-1");
    }

    @Test
    void doesNotWaitLongerThanTheLimit() throws Exception {
        osv.batchResponses.add("{\"results\":[{\"vulns\":[{\"id\":\"GHSA-1\"}]}]}");
        osv.vulns.put("GHSA-1", "{\"id\":\"GHSA-1\",\"database_specific\":{\"severity\":\"CRITICAL\"}}");
        osv.lookupStatuses.add(429);
        osv.retryAfter = "3600";

        assertThat(client().query(List.of(TEXT)).get(TEXT)).extracting(OsvClient.Vuln::severity)
                .containsExactly(OsvClient.NOT_LOADED);
        assertThat(osv.lookups).hasSize(1);
        assertThat(waits).isEmpty();
    }

    @Test
    void stopsWaitingWhenTheTimeForTheWholeCheckIsUsedUp() throws Exception {
        StringBuilder found = new StringBuilder();
        for (int i = 1; i <= 40; i++) {
            found.append(i == 1 ? "" : ",").append("{\"id\":\"GHSA-").append(i).append("\"}");
            osv.vulns.put("GHSA-" + i, "{\"id\":\"GHSA-" + i + "\",\"database_specific\":{\"severity\":\"HIGH\"}}");
        }
        osv.batchResponses.add("{\"results\":[{\"vulns\":[" + found + "]}]}");
        for (int i = 0; i < 200; i++) {
            osv.lookupStatuses.add(503);
        }
        osv.retryAfter = "30";

        assertThat(client().query(List.of(TEXT)).get(TEXT)).hasSize(40)
                .extracting(OsvClient.Vuln::severity).containsOnly(OsvClient.NOT_LOADED);
        assertThat(waits.stream().reduce(Duration.ZERO, Duration::plus)).isEqualTo(OsvClient.TOTAL_WAIT);
        assertThat(osv.lookups).hasSize(42);
    }

    @Test
    void readsRetryAfterAsSecondsOrADate() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        assertThat(OsvClient.retryAfter("7", now)).isEqualTo(Duration.ofSeconds(7));
        assertThat(OsvClient.retryAfter("Thu, 01 Jan 2026 00:00:05 GMT", now)).isEqualTo(Duration.ofSeconds(5));
        assertThat(OsvClient.retryAfter("Wed, 31 Dec 2025 23:00:00 GMT", now)).isEqualTo(Duration.ZERO);
        assertThat(OsvClient.retryAfter("soon", now)).isNull();
        assertThat(OsvClient.retryAfter(null, now)).isNull();
    }

    @Test
    void failsOnErrorStatusAndUnexpectedBodies() {
        osv.batchResponses.add("<html>");
        assertThatThrownBy(() -> client().query(List.of(TEXT)))
                .isInstanceOf(IOException.class).hasMessageContaining("unexpected response");

        osv.batchResponses.set(0, "{\"results\":[]}");
        assertThatThrownBy(() -> client().query(List.of(TEXT)))
                .isInstanceOf(IOException.class).hasMessageContaining("expected 1 results");

        osv.batchStatus = 503;
        assertThatThrownBy(() -> client().query(List.of(TEXT)))
                .isInstanceOf(IOException.class).hasMessageContaining("HTTP 503");
    }
}
