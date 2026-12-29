package com.example.scout;

import com.example.scout.model.Records.*;
import com.example.scout.model.Scenario;
import com.example.scout.model.ServiceApi.Hold;
import com.example.scout.model.ServiceApi.SearchResult;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

import java.net.HttpCookie;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;

import static com.example.scout.model.Scenario.*;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"scout.provider=local", "scout.retrieval=local"})
class ServiceApiTest {
    @LocalServerPort int port;
    @Autowired Probe probe;

    private RestClient http() { return RestClient.create("http://127.0.0.1:" + port); }

    private RestClient session(Scenario scenario) {
        var response = http().post().uri("/api/chat")
                .body(Map.of("scenario", scenario, "question", AMBIGUOUS.question)).retrieve().toBodilessEntity();
        var cookie = HttpCookie.parse(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE)).getFirst();
        return http().mutate().defaultHeader(HttpHeaders.COOKIE, "JSESSIONID=" + cookie.getValue()).build();
    }

    private Reply ask(Scenario scenario) {
        return http().post().uri("/api/chat").body(Map.of("scenario", scenario, "question", scenario.question))
                .retrieve().body(Reply.class);
    }

    private int status(RestClient.RequestHeadersSpec<?> request) {
        return request.exchange((req, res) -> res.getStatusCode().value());
    }

    @Test
    void enforceSessionAndRejectScopeOverridesOnAllBankingRoutes() {
        var anonymous = http();
        var denied = session(DENIED);
        var customer = session(CHECK);
        for (String path : List.of("account/balance", "deposits", "deposits/CHK-47", "trades/unsettled",
                "transfers/pending", "restrictions", "margin/requirements")) {
            String uri = "/api/me/" + path;
            assertThat(status(anonymous.get().uri(uri))).as(path).isEqualTo(401);
            assertThat(status(denied.get().uri(uri))).as(path).isEqualTo(403);
            assertThat(status(customer.get().uri(uri + "?account=other"))).as(path).isEqualTo(400);
        }
    }

    @Test
    void depositsAreFilteredAndScopedToTheCurrentFixture() {
        var both = session(MULTIPLE);
        var one = session(CHECK);
        var balance = one.get().uri("/api/me/account/balance").retrieve().body(Balance.class);
        assertThat(balance).isEqualTo(new Balance(1200, 200, "PENDING_CHECK", "CHK-47"));
        var deposits = both.get().uri("/api/me/deposits?type=CHECK&amount=1000&depositedOn=2027-01-04&time=afternoon")
                .retrieve().body(Deposit[].class);
        assertThat(deposits).extracting(Deposit::id).containsExactly("CHK-48");
        assertThat(both.get().uri("/api/me/deposits/CHK-48").retrieve().body(Deposit.class)).isEqualTo(deposits[0]);
        assertThat(status(one.get().uri("/api/me/deposits/CHK-48"))).isEqualTo(404);
        for (String query : List.of("amount=-1", "amount=1&amount=2", "time=night", "type=WIRE", "scenario=MULTIPLE")) {
            assertThat(status(one.get().uri("/api/me/deposits?" + query))).as(query).isEqualTo(400);
        }
    }

    @ParameterizedTest
    @CsvSource({"TRADE,trades/unsettled,TRADES,T1", "TRANSFER,transfers/pending,TRANSFERS,F1",
            "RESTRICTED,restrictions,RESTRICTIONS,R1", "MARGIN,margin/requirements,MARGIN,M1"})
    void confirmedHoldsCiteTheCorrectApi(Scenario scenario, String path, String kind, String id) {
        var hold = session(scenario).get().uri("/api/me/" + path).retrieve().body(Hold.class);
        assertThat(hold.kind().name()).isEqualTo(kind);
        assertThat(hold.amount()).isEqualTo(1000);
        assertThat(hold.currency()).isEqualTo("USD");
        var reply = ask(scenario);
        assertThat(reply.evidence()).extracting(Source::id).containsExactly("A1", id);
        var requests = reply.trace().getLast().detail();
        assertThat(requests).contains("GET /api/me/" + path + " · 200");
        assertThat(requests.lines().count()).isEqualTo(scenario == MARGIN ? 6 : 5);
    }

    @Test
    void policySearchAcceptsOnlyKnownQueriesAndReturnsNoExpiredMatch() {
        String path = "/api/policies/search";
        var request = http().post().uri(path).body(Map.of("query", "CHECK"));
        assertThat(request.retrieve().body(SearchResult.class).match().passage().article().file()).isEqualTo("checks.md");
        var stale = http().post().uri(path).body(Map.of("query", "CHECK", "archiveOnly", true));
        assertThat(stale.retrieve().body(SearchResult.class).match()).isNull();
        assertThat(status(http().post().uri(path).body(Map.of("query", "nonsense")))).isEqualTo(400);
        assertThat(status(http().post().uri(path).body(Map.of("query", "CHECK", "account", "other")))).isEqualTo(400);
        assertThat(ask(POLICY).trace().getLast().detail()).startsWith("POST /api/policies/search").doesNotContain("/me/");
    }

    @Test
    void partialFailureRetainsOnlyVerifiedBalanceAndRedactsIdentifiers() {
        var reply = ask(DEPOSIT_OUTAGE);
        assertThat(reply.handoff().sources()).containsExactly("A1");
        assertThat(reply.answer()).doesNotContain("January", "$");
        assertThat(reply.trace().get(reply.trace().size() - 2).detail())
                .contains("GET /api/me/deposits/{id} · 503", "POST /api/policies/search · 200")
                .doesNotContain("CHK-47", "JSESSIONID");
    }

    @Test
    void threeRequestsOverlapAndOnlyBankingGetsACookie() {
        probe.gate = new CountDownLatch(3);
        try {
            var reply = ask(CHECK);
            assertThat(reply.status()).isEqualTo("Verified");
            assertThat(probe.cookies).containsExactlyInAnyOrderEntriesOf(Map.of("/api/me/account/balance", true,
                    "/api/me/deposits", true, "/api/policies/search", false));
            assertThat(reply.trace().getLast().detail()).contains("GET /api/me/deposits · 200")
                    .doesNotContain("?", "amount=", "JSESSIONID", "CHK-47");
        } finally {
            probe.gate = null;
        }
    }

    @Test
    void slowDepositServiceStopsTheAnswer() {
        probe.slow = true;
        try {
            var reply = ask(CHECK);
            assertThat(reply.handoff().reason()).isEqualTo("Lookup timed out");
            assertThat(reply.answer()).doesNotContain("January");
        } finally {
            probe.slow = false;
        }
    }

    @TestConfiguration
    static class Probe {
        volatile CountDownLatch gate;
        volatile boolean slow;
        final Map<String, Boolean> cookies = new ConcurrentHashMap<>();

        @Bean
        Filter interceptReads() {
            return (request, response, chain) -> {
                var http = (HttpServletRequest) request;
                String path = http.getRequestURI();
                var latch = gate;
                try {
                    if (latch != null && Set.of("/api/me/account/balance", "/api/me/deposits", "/api/policies/search").contains(path)) {
                        cookies.put(path, http.getHeader(HttpHeaders.COOKIE) != null);
                        latch.countDown();
                        // A sequential implementation will fail on its first read.
                        if (!latch.await(1, TimeUnit.SECONDS)) {
                            ((HttpServletResponse) response).sendError(503);
                            return;
                        }
                    }
                    if (slow && path.equals("/api/me/deposits")) Thread.sleep(2200);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new jakarta.servlet.ServletException(e);
                }
                chain.doFilter(request, response);
            };
        }
    }
}
