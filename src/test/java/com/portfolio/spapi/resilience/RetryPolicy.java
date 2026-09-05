package com.portfolio.spapi.resilience;

import com.portfolio.spapi.config.ConfigManager;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The rules for retrying a failed SP-API call.
 *
 * <p>Deliberately a pure value object with no I/O, so the backoff arithmetic can be
 * asserted directly instead of being inferred from timing measurements.
 *
 * <h2>Which statuses are retried</h2>
 * Only 429 and the 5xx family. A 400 or 404 is the client being wrong, and retrying
 * it wastes quota to arrive at the same answer; a 403 means the credential is bad,
 * and retrying with the same bad credential is how integrations get rate-limited
 * into a corner.
 *
 * <h2>Why jitter</h2>
 * Pure exponential backoff synchronises every client that failed at the same
 * moment, so they all retry at the same moment and throttle each other again. This
 * uses the "equal jitter" form — half the delay fixed, half random — which keeps
 * the growth curve assertable while still spreading the load:
 *
 * <pre>{@code delay = base/2 + random(0, base/2]  =>  base/2 <= delay <= base}</pre>
 */
public final class RetryPolicy {

    /** Throttling plus transient server faults. Nothing a retry cannot fix. */
    private static final Set<Integer> RETRYABLE_STATUSES = Set.of(429, 500, 502, 503, 504);

    private final int maxAttempts;
    private final long initialBackoffMs;
    private final double multiplier;
    private final long maxBackoffMs;
    private final boolean jitter;

    private RetryPolicy(int maxAttempts, long initialBackoffMs, double multiplier,
                        long maxBackoffMs, boolean jitter) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be at least 1, got " + maxAttempts);
        }
        this.maxAttempts = maxAttempts;
        this.initialBackoffMs = initialBackoffMs;
        this.multiplier = multiplier;
        this.maxBackoffMs = maxBackoffMs;
        this.jitter = jitter;
    }

    /**
     * Policy from configuration. {@code SP_API_MAX_RETRIES} counts <em>retries</em>,
     * so total attempts is one more than that — an off-by-one here is the difference
     * between "3 retries" and "3 attempts".
     */
    public static RetryPolicy fromConfig() {
        ConfigManager config = ConfigManager.get();
        return new RetryPolicy(
                config.maxRetries() + 1,
                config.initialBackoffMs(),
                config.backoffMultiplier(),
                config.maxBackoffMs(),
                config.backoffJitter());
    }

    public static RetryPolicy of(int maxAttempts, long initialBackoffMs, double multiplier,
                                 long maxBackoffMs, boolean jitter) {
        return new RetryPolicy(maxAttempts, initialBackoffMs, multiplier, maxBackoffMs, jitter);
    }

    /** Same policy with jitter switched off, so tests can assert exact delays. */
    public RetryPolicy withoutJitter() {
        return new RetryPolicy(maxAttempts, initialBackoffMs, multiplier, maxBackoffMs, false);
    }

    public RetryPolicy withMaxAttempts(int attempts) {
        return new RetryPolicy(attempts, initialBackoffMs, multiplier, maxBackoffMs, jitter);
    }

    public RetryPolicy withInitialBackoffMs(long ms) {
        return new RetryPolicy(maxAttempts, ms, multiplier, maxBackoffMs, jitter);
    }

    // ---- Decisions --------------------------------------------------------

    public boolean isRetryable(int statusCode) {
        return RETRYABLE_STATUSES.contains(statusCode);
    }

    public boolean hasAttemptsLeft(int attemptsMade) {
        return attemptsMade < maxAttempts;
    }

    /**
     * The undelayed exponential base for a 1-based attempt number, capped at
     * {@code maxBackoffMs}. Attempt 1 waits {@code initialBackoffMs}, attempt 2
     * waits that times the multiplier, and so on.
     */
    public long baseDelayMs(int attemptNumber) {
        if (attemptNumber < 1) {
            throw new IllegalArgumentException("attemptNumber is 1-based, got " + attemptNumber);
        }
        double raw = initialBackoffMs * Math.pow(multiplier, attemptNumber - 1d);
        return (long) Math.min(raw, (double) maxBackoffMs);
    }

    /** The delay actually to be applied, jitter included if enabled. */
    public long delayMs(int attemptNumber) {
        long base = baseDelayMs(attemptNumber);
        if (!jitter || base == 0) {
            return base;
        }
        long half = base / 2;
        return half + ThreadLocalRandom.current().nextLong(half + 1);
    }

    /**
     * The delay to apply, preferring the server's {@code Retry-After} when it sent
     * one. Capped at {@code maxBackoffMs} so a hostile or mistaken header cannot
     * stall a build for an hour.
     */
    public long delayMs(int attemptNumber, Duration retryAfter) {
        if (retryAfter == null) {
            return delayMs(attemptNumber);
        }
        return Math.min(retryAfter.toMillis(), maxBackoffMs);
    }

    // ---- Accessors --------------------------------------------------------

    public int maxAttempts() {
        return maxAttempts;
    }

    public long initialBackoffMs() {
        return initialBackoffMs;
    }

    public double multiplier() {
        return multiplier;
    }

    public long maxBackoffMs() {
        return maxBackoffMs;
    }

    public boolean jitterEnabled() {
        return jitter;
    }

    @Override
    public String toString() {
        return "RetryPolicy{maxAttempts=" + maxAttempts
                + ", initial=" + initialBackoffMs + "ms"
                + ", x" + multiplier
                + ", cap=" + maxBackoffMs + "ms"
                + ", jitter=" + jitter + "}";
    }
}
