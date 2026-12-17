package com.example.candidates.config;

import com.example.candidates.common.ProblemDetailWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lightweight per-instance token-bucket rate limiter per client remote IP with bounded map size.
 * In horizontally scaled deployments, pair this with edge/API-gateway or distributed rate limiting.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final long NANOS_PER_MINUTE = 60_000_000_000L;

    private final AppRateLimitProperties properties;
    private final ProblemDetailWriter problemDetailWriter;
    private final ConcurrentHashMap<String, TokenBucket> buckets = new ConcurrentHashMap<>();

    public RateLimitFilter(AppRateLimitProperties properties, ProblemDetailWriter problemDetailWriter) {
        this.properties = properties;
        this.problemDetailWriter = problemDetailWriter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!properties.isEnabled()) {
            return true;
        }
        String path = request.getRequestURI();
        return path.startsWith("/actuator/health");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String clientKey = request.getRemoteAddr();
        if (clientKey == null || clientKey.isBlank()) {
            clientKey = "unknown";
        }

        evictIfNeeded();
        long nowNanos = System.nanoTime();
        TokenBucket bucket = buckets.computeIfAbsent(clientKey,
                ignored -> new TokenBucket(properties.getBurstCapacity(), nowNanos));

        RateLimitDecision decision = bucket.tryConsume(
                nowNanos, properties.getBurstCapacity(), properties.getRequestsPerMinute());

        response.setHeader("X-RateLimit-Remaining", String.valueOf(decision.remainingTokens()));
        if (!decision.allowed()) {
            response.setHeader("Retry-After", String.valueOf(decision.retryAfterSeconds()));
            problemDetailWriter.write(request, response, HttpStatus.TOO_MANY_REQUESTS,
                    "Rate limit exceeded. Please retry later.");
            return;
        }

        filterChain.doFilter(request, response);
    }

    private void evictIfNeeded() {
        if (buckets.size() < properties.getMaxTrackedClients()) {
            return;
        }
        long staleThreshold = System.nanoTime() - (2 * NANOS_PER_MINUTE);
        Iterator<Map.Entry<String, TokenBucket>> iterator = buckets.entrySet().iterator();
        int removed = 0;
        while (iterator.hasNext() && (buckets.size() >= properties.getMaxTrackedClients() || removed < 100)) {
            Map.Entry<String, TokenBucket> entry = iterator.next();
            if (entry.getValue().lastRefillNanos() < staleThreshold || buckets.size() >= properties.getMaxTrackedClients()) {
                iterator.remove();
                removed++;
            }
        }
    }

    private record RateLimitDecision(boolean allowed, int remainingTokens, long retryAfterSeconds) {
    }

    private static final class TokenBucket {
        private double tokens;
        private long lastRefillNanos;

        TokenBucket(int initialTokens, long nowNanos) {
            this.tokens = initialTokens;
            this.lastRefillNanos = nowNanos;
        }

        synchronized long lastRefillNanos() {
            return lastRefillNanos;
        }

        synchronized RateLimitDecision tryConsume(long nowNanos, int burstCapacity, int requestsPerMinute) {
            long elapsed = Math.max(0L, nowNanos - lastRefillNanos);
            double refillRatePerNano = (double) requestsPerMinute / NANOS_PER_MINUTE;
            tokens = Math.min(burstCapacity, tokens + elapsed * refillRatePerNano);
            lastRefillNanos = nowNanos;

            if (tokens >= 1.0) {
                tokens -= 1.0;
                return new RateLimitDecision(true, (int) Math.floor(tokens), 0L);
            }
            double needed = 1.0 - tokens;
            long waitSeconds = Math.max(1L, (long) Math.ceil(needed / ((double) requestsPerMinute / 60.0)));
            return new RateLimitDecision(false, 0, waitSeconds);
        }
    }
}
