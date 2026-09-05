package com.portfolio.spapi.resilience;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for the backoff arithmetic.
 *
 * <p>These exist alongside the Cucumber scenarios rather than instead of them, because
 * they answer a different question. A scenario proves "a throttled call eventually
 * succeeded"; these prove the delay for attempt 4 is exactly 4000ms, that the cap binds
 * before overflow, and that jitter stays inside its documented band. Driving that
 * through HTTP would mean asserting on a stopwatch, which is both slow and flaky.
 *
 * <p>The boundary cases here are the ones that actually bite in production: the cap
 * engaging, a zero initial backoff, a multiplier of 1.0, and the retry/attempt
 * off-by-one.
 */
@DisplayName("RetryPolicy")
class RetryPolicyTest {

    private static RetryPolicy policy() {
        return RetryPolicy.of(4, 500L, 2.0d, 8_000L, false);
    }

    @Nested
    @DisplayName("retryable status classification")
    class RetryableStatuses {

        @ParameterizedTest(name = "{0} is retryable")
        @ValueSource(ints = {429, 500, 502, 503, 504})
        void throttlingAndServerFaultsAreRetried(int status) {
            assertTrue(policy().isRetryable(status),
                    status + " is transient and should be retried");
        }

        /**
         * The important half of the contract. Retrying a 400 wastes quota to get the
         * same answer, and retrying a 403 with the same bad credential is how an
         * integration throttles itself into a corner.
         */
        @ParameterizedTest(name = "{0} is not retryable")
        @ValueSource(ints = {200, 201, 301, 400, 401, 403, 404, 409, 422})
        void clientErrorsAndSuccessesAreNotRetried(int status) {
            assertFalse(policy().isRetryable(status),
                    status + " will not change on a retry, so retrying only burns quota");
        }
    }

    @Nested
    @DisplayName("exponential backoff curve")
    class BackoffCurve {

        @ParameterizedTest(name = "attempt {0} waits {1}ms")
        @CsvSource({
                "1, 500",    // initial
                "2, 1000",   // x2
                "3, 2000",
                "4, 4000",
                "5, 8000",   // reaches the cap exactly
                "6, 8000",   // capped
                "20, 8000",  // still capped, no overflow
        })
        void delayDoublesUntilItHitsTheCap(int attempt, long expectedMs) {
            assertEquals(expectedMs, policy().baseDelayMs(attempt));
        }

        @Test
        @DisplayName("attempt numbering is 1-based and rejects anything lower")
        void attemptNumberIsOneBased() {
            RetryPolicy policy = policy();
            assertAll(
                    () -> assertEquals(500L, policy.baseDelayMs(1),
                            "attempt 1 waits the initial backoff, un-multiplied"),
                    () -> assertThrows(IllegalArgumentException.class, () -> policy.baseDelayMs(0)),
                    () -> assertThrows(IllegalArgumentException.class, () -> policy.baseDelayMs(-1)));
        }

        @Test
        @DisplayName("a multiplier of 1.0 gives fixed-interval retries")
        void multiplierOfOneIsConstantDelay() {
            RetryPolicy flat = RetryPolicy.of(5, 250L, 1.0d, 8_000L, false);
            assertAll(
                    () -> assertEquals(250L, flat.baseDelayMs(1)),
                    () -> assertEquals(250L, flat.baseDelayMs(2)),
                    () -> assertEquals(250L, flat.baseDelayMs(5)));
        }

        @Test
        @DisplayName("a zero initial backoff retries immediately rather than dividing by zero")
        void zeroInitialBackoffStaysZero() {
            RetryPolicy immediate = RetryPolicy.of(3, 0L, 2.0d, 1_000L, true);
            assertAll(
                    () -> assertEquals(0L, immediate.baseDelayMs(1)),
                    () -> assertEquals(0L, immediate.baseDelayMs(3)),
                    () -> assertEquals(0L, immediate.delayMs(1),
                            "jitter on a zero base must not produce a delay"));
        }

        @Test
        @DisplayName("the cap binds even when the initial backoff already exceeds it")
        void capBindsOnTheFirstAttempt() {
            RetryPolicy overCap = RetryPolicy.of(3, 30_000L, 2.0d, 5_000L, false);
            assertEquals(5_000L, overCap.baseDelayMs(1));
        }
    }

    @Nested
    @DisplayName("jitter")
    class Jitter {

        /**
         * Equal jitter: {@code base/2 <= delay <= base}. Asserted over many samples
         * because a single draw could land inside the band by luck even if the formula
         * were wrong.
         */
        @Test
        @DisplayName("stays within the equal-jitter band on every draw")
        void jitterStaysWithinItsBand() {
            RetryPolicy jittered = RetryPolicy.of(5, 1_000L, 2.0d, 8_000L, true);

            IntStream.range(0, 500).forEach(i -> {
                long delay = jittered.delayMs(2);
                long base = jittered.baseDelayMs(2);
                assertTrue(delay >= base / 2 && delay <= base,
                        "delay " + delay + "ms outside the equal-jitter band ["
                                + (base / 2) + ", " + base + "]");
            });
        }

        @Test
        @DisplayName("actually varies, rather than being jitter in name only")
        void jitterProducesDifferentValues() {
            RetryPolicy jittered = RetryPolicy.of(5, 1_000L, 2.0d, 8_000L, true);
            long distinct = IntStream.range(0, 200).mapToObj(i -> jittered.delayMs(3)).distinct().count();

            assertTrue(distinct > 1,
                    "Every jittered delay was identical, so clients would still "
                            + "synchronise and re-throttle each other");
        }

        @Test
        @DisplayName("withoutJitter returns the exact curve")
        void withoutJitterIsDeterministic() {
            RetryPolicy exact = RetryPolicy.of(5, 1_000L, 2.0d, 8_000L, true).withoutJitter();
            assertAll(
                    () -> assertFalse(exact.jitterEnabled()),
                    () -> assertEquals(2_000L, exact.delayMs(2)),
                    () -> assertEquals(2_000L, exact.delayMs(2), "must be repeatable"));
        }
    }

    @Nested
    @DisplayName("Retry-After takes precedence over the curve")
    class RetryAfterPrecedence {

        @Test
        @DisplayName("the server's hint is honoured instead of the computed delay")
        void serverHintWins() {
            assertEquals(3_000L, policy().delayMs(1, Duration.ofSeconds(3)),
                    "The server knows when it will accept traffic again; the curve is guessing");
        }

        @Test
        @DisplayName("a null hint falls back to the curve")
        void nullHintFallsBackToCurve() {
            assertEquals(500L, policy().delayMs(1, null));
        }

        /**
         * A {@code Retry-After: 3600} — whether hostile or merely mistaken — must not
         * stall a build for an hour.
         */
        @Test
        @DisplayName("an absurd hint is capped")
        void absurdHintIsCapped() {
            assertEquals(8_000L, policy().delayMs(1, Duration.ofHours(1)));
        }

        @Test
        @DisplayName("a zero hint means retry immediately")
        void zeroHintIsHonoured() {
            assertEquals(0L, policy().delayMs(2, Duration.ZERO));
        }
    }

    @Nested
    @DisplayName("attempt budget")
    class AttemptBudget {

        @Test
        @DisplayName("hasAttemptsLeft is exclusive of the maximum")
        void attemptsLeftBoundary() {
            RetryPolicy policy = RetryPolicy.of(3, 100L, 2.0d, 1_000L, false);
            assertAll(
                    () -> assertTrue(policy.hasAttemptsLeft(0)),
                    () -> assertTrue(policy.hasAttemptsLeft(2), "2 made, 3rd allowed"),
                    () -> assertFalse(policy.hasAttemptsLeft(3), "budget spent"),
                    () -> assertFalse(policy.hasAttemptsLeft(4)));
        }

        @Test
        @DisplayName("a policy with no attempts at all is rejected at construction")
        void zeroAttemptsIsRejected() {
            assertAll(
                    () -> assertThrows(IllegalArgumentException.class,
                            () -> RetryPolicy.of(0, 100L, 2.0d, 1_000L, false)),
                    () -> assertThrows(IllegalArgumentException.class,
                            () -> RetryPolicy.of(-1, 100L, 2.0d, 1_000L, false)));
        }

        @Test
        @DisplayName("a single-attempt policy is legal and means 'never retry'")
        void singleAttemptIsLegal() {
            assertEquals(1, RetryPolicy.of(1, 100L, 2.0d, 1_000L, false).maxAttempts());
        }
    }

    @Nested
    @DisplayName("derived policies")
    class DerivedPolicies {

        @Test
        @DisplayName("withers copy every unrelated field")
        void withersPreserveOtherFields() {
            RetryPolicy base = RetryPolicy.of(4, 500L, 2.0d, 8_000L, true);
            RetryPolicy derived = base.withMaxAttempts(9).withInitialBackoffMs(25L);

            assertAll(
                    () -> assertEquals(9, derived.maxAttempts()),
                    () -> assertEquals(25L, derived.initialBackoffMs()),
                    () -> assertEquals(2.0d, derived.multiplier()),
                    () -> assertEquals(8_000L, derived.maxBackoffMs()),
                    () -> assertTrue(derived.jitterEnabled()));
        }

        @Test
        @DisplayName("the original is untouched, so a policy can be shared safely")
        void withersDoNotMutate() {
            RetryPolicy base = RetryPolicy.of(4, 500L, 2.0d, 8_000L, true);
            base.withMaxAttempts(99).withoutJitter();

            assertAll(
                    () -> assertEquals(4, base.maxAttempts()),
                    () -> assertTrue(base.jitterEnabled()));
        }
    }

    /**
     * The off-by-one that separates "3 retries" from "3 attempts". Getting it wrong
     * means the suite silently tests a different policy than the one configured.
     */
    @Test
    @DisplayName("fromConfig treats SP_API_MAX_RETRIES as retries, not total attempts")
    void configuredRetriesAreOneFewerThanAttempts() {
        String key = "SP_API_MAX_RETRIES";
        String original = System.getProperty(key);
        try {
            System.setProperty(key, "3");
            assertEquals(4, RetryPolicy.fromConfig().maxAttempts(),
                    "3 retries means 1 initial attempt plus 3 more");
        } finally {
            if (original == null) {
                System.clearProperty(key);
            } else {
                System.setProperty(key, original);
            }
        }
    }
}
