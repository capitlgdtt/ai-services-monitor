package com.lintech.aiservicesmonitor.ingestion;

import crawlercommons.robots.SimpleRobotRulesParser;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.springframework.http.HttpStatus;
import java.util.function.Function;
import org.springframework.web.server.ResponseStatusException;


import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

class CatalogClient {
    private static final String AGENT = "AiServicesMonitor";
    private final String source;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final Retry retry;
    private final CircuitBreaker breaker;
    private final RateLimiter limiter;

    CatalogClient(String source) {
        this.source = source;
        retry = Retry.of(source, RetryConfig.custom()
                .maxAttempts(2).waitDuration(Duration.ofSeconds(1)).retryExceptions(IOException.class).build());
        breaker = CircuitBreaker.of(source, CircuitBreakerConfig.custom()
                .slidingWindowSize(5).minimumNumberOfCalls(3).waitDurationInOpenState(Duration.ofSeconds(60)).build());
        limiter = RateLimiter.of(source, RateLimiterConfig.custom()
                .limitForPeriod(1).limitRefreshPeriod(Duration.ofSeconds(15)).timeoutDuration(Duration.ZERO).build());
    }

    <T> T fetch(URI models, Function<String, T> parser) {
        if (!limiter.acquirePermission()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Collection is rate limited");
        }
        try {
            return breaker.executeCallable(() -> {
                URI robots = models.resolve("/robots.txt");
                String rules = get(robots, true);
                if (!new SimpleRobotRulesParser().parseContent(robots.toString(),
                        rules.getBytes(StandardCharsets.UTF_8), "text/plain", List.of(AGENT))
                        .isAllowed(models.toString())) {
                    throw new IOException("Collection disallowed by robots.txt");
                }
                return parser.apply(get(models, false));
            });
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Collection interrupted", ex);
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    source + " collection unavailable", ex);
        }
    }

    private String get(URI uri, boolean robots) throws Exception {
        return retry.executeCallable(() -> {
            URI target = uri;
            for (int redirects = 0; redirects <= 4; redirects++) {
                var request = HttpRequest.newBuilder(target).header("User-Agent", AGENT)
                        .timeout(Duration.ofSeconds(15)).GET().build();
                var response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                if (status == 200) {
                    if (robots && response.headers().firstValue("content-type").orElse("").startsWith("text/html")) return "";
                    return response.body();
                }
                if (robots && java.util.Set.of(301,302,303,307,308).contains(status)) {
                    URI next = target.resolve(response.headers().firstValue("location").orElseThrow());
                    if (!uri.getScheme().equals(next.getScheme()) || !uri.getAuthority().equals(next.getAuthority())) {
                        throw new IllegalStateException("Cross-origin robots redirect");
                    }
                    target = next;
                    continue;
                }
                if (robots && status == 404) return "";
                if (status >= 500) throw new IOException("Upstream HTTP " + status);
                throw new IllegalStateException("Upstream HTTP " + status);
            }
            throw new IllegalStateException("Too many robots redirects");
        });
    }
}
