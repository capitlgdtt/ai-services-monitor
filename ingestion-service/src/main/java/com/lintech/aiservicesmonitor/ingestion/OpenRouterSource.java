package com.lintech.aiservicesmonitor.ingestion;

import crawlercommons.robots.SimpleRobotRulesParser;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

@Component
class OpenRouterSource {
    static final URI MODELS = URI.create("https://openrouter.ai/api/v1/models");
    private static final String AGENT = "AiServicesMonitor";
    private final ObjectMapper json;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final Retry retry = Retry.of("openrouter", RetryConfig.custom()
            .maxAttempts(2).waitDuration(Duration.ofSeconds(1)).retryExceptions(IOException.class).build());
    private final CircuitBreaker breaker = CircuitBreaker.of("openrouter", CircuitBreakerConfig.custom()
            .slidingWindowSize(5).minimumNumberOfCalls(3).waitDurationInOpenState(Duration.ofSeconds(60)).build());
    private final RateLimiter limiter = RateLimiter.of("openrouter", RateLimiterConfig.custom()
            .limitForPeriod(1).limitRefreshPeriod(Duration.ofSeconds(15)).timeoutDuration(Duration.ZERO).build());

    OpenRouterSource(ObjectMapper json) {
        this.json = json;
    }

    OpenRouterCatalog fetch(URI models) {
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
                return OpenRouterCatalog.parse(json, get(models, false));
            });
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Collection interrupted", ex);
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "OpenRouter collection unavailable", ex);
        }
    }

    private String get(URI uri, boolean robots) throws Exception {
        return retry.executeCallable(() -> {
            var request = HttpRequest.newBuilder(uri).header("User-Agent", AGENT)
                    .timeout(Duration.ofSeconds(15)).GET().build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            if (status == 200) return response.body();
            if (robots && status == 404) return "";
            if (status >= 500) throw new IOException("Upstream HTTP " + status);
            throw new IllegalStateException("Upstream HTTP " + status);
        });
    }
}
