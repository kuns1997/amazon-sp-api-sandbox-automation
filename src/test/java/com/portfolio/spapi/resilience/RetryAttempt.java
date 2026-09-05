package com.portfolio.spapi.resilience;

import java.time.Duration;
import java.util.Optional;

/**
 * A record of one attempt, kept so scenarios can assert on what the retry logic
 * actually did rather than inferring it from elapsed wall-clock time.
 *
 * @param number        1-based attempt number
 * @param statusCode    HTTP status, or -1 when the attempt threw instead of responding
 * @param failure       the exception, when the attempt threw
 * @param retryAfter    the server's Retry-After hint, when it sent one
 * @param appliedDelayMs the delay applied before the <em>next</em> attempt; 0 on the last
 * @param usedRetryAfter whether that delay came from Retry-After rather than the backoff curve
 */
public record RetryAttempt(
        int number,
        int statusCode,
        Throwable failure,
        Duration retryAfter,
        long appliedDelayMs,
        boolean usedRetryAfter) {

    public static RetryAttempt responded(int number, int statusCode, Duration retryAfter,
                                         long appliedDelayMs, boolean usedRetryAfter) {
        return new RetryAttempt(number, statusCode, null, retryAfter, appliedDelayMs, usedRetryAfter);
    }

    public static RetryAttempt threw(int number, Throwable failure, long appliedDelayMs) {
        return new RetryAttempt(number, -1, failure, null, appliedDelayMs, false);
    }

    public boolean didThrow() {
        return failure != null;
    }

    public Optional<Duration> retryAfterHint() {
        return Optional.ofNullable(retryAfter);
    }

    @Override
    public String toString() {
        String outcome = didThrow()
                ? failure.getClass().getSimpleName()
                : "HTTP " + statusCode;
        return "attempt " + number + ": " + outcome
                + (appliedDelayMs > 0
                ? " -> waited " + appliedDelayMs + "ms" + (usedRetryAfter ? " (Retry-After)" : " (backoff)")
                : "");
    }
}
