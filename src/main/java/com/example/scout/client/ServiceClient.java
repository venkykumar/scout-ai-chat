package com.example.scout.client;

import com.example.scout.model.Records.*;
import com.example.scout.model.ServiceApi;
import com.example.scout.model.ServiceApi.*;
import com.example.scout.rag.PolicyIndex.Match;
import com.example.scout.rag.PolicyQuery;
import org.springframework.boot.web.servlet.context.ServletWebServerInitializedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;

import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;

@Component
public class ServiceClient {
    private volatile RestClient http;

    @EventListener
    void ready(ServletWebServerInitializedEvent event) {
        // Never derive a cookie-bearing destination from the inbound Host header.
        var transport = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
                .followRedirects(HttpClient.Redirect.NEVER).version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(700)).build();
        var factory = new JdkClientHttpRequestFactory(transport);
        factory.setReadTimeout(Duration.ofMillis(1500));
        http = RestClient.builder().requestFactory(factory)
                .baseUrl("http://127.0.0.1:" + event.getWebServer().getPort()).build();
    }

    public Calls forSession(String sessionId, boolean archiveOnly) {
        return new Calls(http, sessionId, archiveOnly);
    }

    public static final class Failure extends RuntimeException {
        public final String route;
        public final int status;

        private Failure(String route, int status) {
            this.route = route;
            this.status = status;
        }
    }

    /** A single chat turn. Record only route templates, never cookies, filters or identifiers. */
    public static final class Calls {
        private final RestClient http;
        private final String sessionId;
        private final boolean archiveOnly;
        private final ConcurrentLinkedQueue<String> requests = new ConcurrentLinkedQueue<>();

        private Calls(RestClient http, String sessionId, boolean archiveOnly) {
            this.http = http;
            this.sessionId = sessionId;
            this.archiveOnly = archiveOnly;
        }

        public List<String> trace() { return List.copyOf(requests); }

        public Balance balance() {
            return get(ServiceApi.BALANCE, Balance.class);
        }

        public List<Deposit> checks(Route filters, String reference) {
            if (reference != null) {
                Deposit d = get(ServiceApi.DEPOSIT, Deposit.class, reference);
                return d.matches(filters) ? List.of(d) : List.of();
            }
            var request = http.get().uri(b -> b.path(ServiceApi.DEPOSITS).queryParam("type", "CHECK")
                    .queryParamIfPresent("amount", Optional.ofNullable(filters.amount()))
                    .queryParamIfPresent("depositedOn", Optional.ofNullable(filters.date()))
                    .queryParamIfPresent("time", Optional.ofNullable(filters.time())).build());
            return List.of(bank(ServiceApi.DEPOSITS, request, Deposit[].class));
        }

        public Hold diagnostic(Read read) {
            if (read == Read.DEPOSITS) {
                var all = checks(new Route(Intent.CHECK_AVAILABILITY, null, null, null), null);
                return new Hold(read, all.stream().mapToInt(Deposit::amount).sum(), "USD");
            }
            String path = switch (read) {
                case TRADES -> ServiceApi.TRADES;
                case TRANSFERS -> ServiceApi.TRANSFERS;
                case RESTRICTIONS -> ServiceApi.RESTRICTIONS;
                case MARGIN -> ServiceApi.MARGIN;
                default -> throw new IllegalArgumentException();
            };
            Hold hold = get(path, Hold.class);
            if (hold.kind() != read || !"USD".equals(hold.currency()) || hold.amount() < 0) {
                throw new Failure(path, 0);
            }
            return hold;
        }

        public Optional<Match> search(PolicyQuery query) {
            var request = http.post().uri(ServiceApi.POLICY).body(new Search(query, archiveOnly));
            return Optional.ofNullable(send("POST", ServiceApi.POLICY, request, SearchResult.class).match());
        }

        private <T> T get(String path, Class<T> type, Object... values) {
            return bank(path, http.get().uri(path, values), type);
        }

        private <T> T bank(String path, RestClient.RequestHeadersSpec<?> request, Class<T> type) {
            return send("GET", path, request.header(HttpHeaders.COOKIE, "JSESSIONID=" + sessionId), type);
        }

        private <T> T send(String method, String path, RestClient.RequestHeadersSpec<?> request, Class<T> type) {
            long start = System.nanoTime();
            String outcome = "failed";
            try {
                var response = request.retrieve().toEntity(type);
                outcome = Integer.toString(response.getStatusCode().value());
                if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                    throw new Failure(path, response.getStatusCode().value());
                }
                return response.getBody();
            } catch (RestClientResponseException e) {
                outcome = Integer.toString(e.getStatusCode().value());
                throw new Failure(path, e.getStatusCode().value());
            } catch (RestClientException e) {
                boolean timeout = e.contains(HttpTimeoutException.class) || e.contains(java.net.SocketTimeoutException.class);
                if (timeout) outcome = "timeout";
                throw new Failure(path, timeout ? 408 : 0);
            } finally {
                long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                requests.add(method + " " + path + " · " + outcome + " · " + ms + " ms");
            }
        }
    }
}
