package com.portfolio.spapi.resilience;

import com.portfolio.spapi.ratelimit.RateLimitHeader;
import io.restassured.response.Response;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Executes a call under a {@link RetryPolicy} and keeps a full record of what it
 * did, so scenarios can assert on the retry behaviour itself.
 *
 * <h2>Why the sleeper is injectable</h2>
 * A realistic policy (500ms doubling, three retries) spends 3.5 seconds asleep per
 * exhausted call. Across a dozen scenarios that is most of the suite's runtime spent
 * proving nothing. {@link #recording} therefore captures the delays it <em>would</em>
 * have applied without waiting, which is both faster and a stronger assertion: it
 * checks the computed delay exactly, rather than inferring it from a stopwatch.
 *
 * <p>One scenario still uses {@link #realTime} with a small initial backoff, so that
 * the wall-clock effect is genuinely exercised rather than assumed.
 *
 * <h2>Stopping safely</h2>
 * On exhaustion the executor stops. If the last attempt produced a response, that
 * response is returned with {@link #isExhausted()} set, so the caller sees the real
 * final status instead of an exception. If every attempt threw, the last exception is
 * wrapped in a {@link RetryExhaustedException} that names the attempt count — never
 * an infinite loop, and never a silently swallowed failure.
 */
public class RetryableExecutor {

    /** Where the waiting happens, so it can be replaced in tests. */
    public interface Sleeper {
        void pause(long millis);
    }

    /** Records requested delays without waiting. */
    public static final class RecordingSleeper implements Sleeper {

        private final List<Long> requested = new ArrayList<>();

        @Override
        public void pause(long millis) {
            requested.add(millis);
        }

        public List<Long> requested() {
            return List.copyOf(requested);
        }

        public long totalMs() {
            return requested.stream().mapToLong(Long::longValue).sum();
        }
    }

    /** Actually waits. */
    public static final class RealSleeper implements Sleeper {

        @Override
        public void pause(long millis) {
            if (millis <= 0) {
                return;
            }
            try {
                Thread.sleep(millis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while backing off", e);
            }
        }
    }

    private final RetryPolicy policy;
    private final Sleeper sleeper;
    private final List<RetryAttempt> attempts = new ArrayList<>();

    private boolean exhausted;

    private RetryableExecutor(RetryPolicy policy, Sleeper sleeper) {
        this.policy = policy;
        this.sleeper = sleeper;
    }

    /** Computes delays but does not wait. The default for most scenarios. */
    public static RetryableExecutor recording(RetryPolicy policy) {
        return new RetryableExecutor(policy, new RecordingSleeper());
    }

    /** Applies real delays. Use with a small initial backoff. */
    public static RetryableExecutor realTime(RetryPolicy policy) {
        return new RetryableExecutor(policy, new RealSleeper());
    }

    // ---- Execution --------------------------------------------------------

    /**
     * Calls {@code call} until it succeeds, returns a non-retryable status, or runs
     * out of attempts.
     *
     * @throws RetryExhaustedException if every attempt threw
     */
    public Response execute(Supplier<Response> call) {
        Throwable lastFailure = null;

        for (int attemptNumber = 1; attemptNumber <= policy.maxAttempts(); attemptNumber++) {
            boolean isLastAttempt = attemptNumber == policy.maxAttempts();

            try {
                Response response = call.get();

                if (!policy.isRetryable(response.statusCode())) {
                    attempts.add(RetryAttempt.responded(
                            attemptNumber, response.statusCode(), null, 0L, false));
                    return response;
                }

                Duration retryAfter = RateLimitHeader.retryAfter(response).orElse(null);

                if (isLastAttempt) {
                    exhausted = true;
                    attempts.add(RetryAttempt.responded(
                            attemptNumber, response.statusCode(), retryAfter, 0L, false));
                    return response;
                }

                long delay = policy.delayMs(attemptNumber, retryAfter);
                attempts.add(RetryAttempt.responded(
                        attemptNumber, response.statusCode(), retryAfter, delay, retryAfter != null));
                sleeper.pause(delay);

            } catch (RuntimeException failure) {
                lastFailure = failure;

                if (isLastAttempt) {
                    exhausted = true;
                    attempts.add(RetryAttempt.threw(attemptNumber, failure, 0L));
                    throw new RetryExhaustedException(
                            "Gave up after " + policy.maxAttempts() + " attempt(s). " + describe(),
                            failure);
                }

                long delay = policy.delayMs(attemptNumber);
                attempts.add(RetryAttempt.threw(attemptNumber, failure, delay));
                sleeper.pause(delay);
            }
        }

        // Unreachable: maxAttempts >= 1 means the loop always returns or throws.
        throw new RetryExhaustedException("Retry loop ended without a result. " + describe(), lastFailure);
    }

    // ---- What happened ----------------------------------------------------

    public List<RetryAttempt> attempts() {
        return List.copyOf(attempts);
    }

    public int attemptCount() {
        return attempts.size();
    }

    /** How many retries followed the first attempt. */
    public int retryCount() {
        return Math.max(0, attempts.size() - 1);
    }

    /** True when the policy ran out of attempts rather than reaching a verdict. */
    public boolean isExhausted() {
        return exhausted;
    }

    public RetryPolicy policy() {
        return policy;
    }

    /** Delays this executor applied, in order. */
    public List<Long> appliedDelaysMs() {
        return attempts.stream().map(RetryAttempt::appliedDelayMs).filter(d -> d > 0).toList();
    }

    public long totalDelayMs() {
        return attempts.stream().mapToLong(RetryAttempt::appliedDelayMs).sum();
    }

    /** True when at least one delay came from a {@code Retry-After} header. */
    public boolean honouredRetryAfter() {
        return attempts.stream().anyMatch(RetryAttempt::usedRetryAfter);
    }

    public Optional<RecordingSleeper> recordedDelays() {
        return sleeper instanceof RecordingSleeper recording
                ? Optional.of(recording)
                : Optional.empty();
    }

    /** Attempt-by-attempt trace, for assertion messages and Allure attachments. */
    public String describe() {
        StringBuilder out = new StringBuilder(policy.toString());
        for (RetryAttempt attempt : attempts) {
            out.append(System.lineSeparator()).append("  ").append(attempt);
        }
        if (exhausted) {
            out.append(System.lineSeparator()).append("  -> attempts exhausted, stopped retrying");
        }
        return out.toString();
    }

    /** Thrown when every attempt threw and the policy ran out. */
    public static class RetryExhaustedException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        public RetryExhaustedException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
