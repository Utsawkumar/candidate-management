package com.example.candidates.candidate;

import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.testcontainers.DockerClientFactory;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Enables PostgreSQL integration tests when TEST_DATABASE_URL is configured or Docker responds quickly.
 * Prevents hanging indefinitely when Windows Docker named pipes are stale/stopped.
 */
public class PostgresAvailableCondition implements ExecutionCondition {

    private static final ConditionEvaluationResult CACHED_RESULT = evaluateEnvironment();

    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
        return CACHED_RESULT;
    }

    private static ConditionEvaluationResult evaluateEnvironment() {
        String externalUrl = resolveExternalDbUrl();
        if (externalUrl != null && !externalUrl.isBlank()) {
            return ConditionEvaluationResult.enabled("Using external PostgreSQL database: " + externalUrl);
        }

        try {
            boolean dockerReady = CompletableFuture
                    .supplyAsync(() -> DockerClientFactory.instance().isDockerAvailable())
                    .get(5, TimeUnit.SECONDS);
            return dockerReady
                    ? ConditionEvaluationResult.enabled("Docker daemon is available for Testcontainers.")
                    : ConditionEvaluationResult.disabled("Docker daemon unavailable; skipping PostgreSQL integration tests.");
        } catch (Exception exception) {
            return ConditionEvaluationResult.disabled(
                    "Docker daemon did not respond within 5s (" + exception.getClass().getSimpleName()
                            + "); skipping PostgreSQL integration tests. Set TEST_DATABASE_URL to run against external PostgreSQL.");
        }
    }

    public static String resolveExternalDbUrl() {
        String prop = System.getProperty("test.postgres.url");
        if (prop != null && !prop.isBlank()) {
            return prop;
        }
        return System.getenv("TEST_DATABASE_URL");
    }
}
