package com.portfolio.spapi.ratelimit;

import io.restassured.builder.ResponseBuilder;
import io.restassured.response.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for throttling-header parsing.
 *
 * <p>Responses are built with {@link ResponseBuilder} rather than mocked. A synthetic
 * response goes through REST Assured's own header handling, so these tests exercise
 * the same case-insensitive lookup the production path uses — a mock would let a
 * casing bug through.
 *
 * <p>The malformed-input cases carry the weight here. These headers arrive from a
 * remote service under load, which is exactly when a parser is likeliest to meet
 * something it did not expect, and exactly when throwing is least acceptable.
 */
@DisplayName("RateLimitHeader")
class RateLimitHeaderTest {

    private static Response withHeader(String name, String value) {
        return new ResponseBuilder()
                .setStatusCode(200)
                .setBody("{}")
                .setHeader("Content-Type", "application/json")
                .setHeader(name, value)
                .build();
    }

    /**
     * A response carrying no throttling headers at all.
     *
     * <p>{@code Content-Type} is set rather than leaving the header list empty: a
     * header-less response cannot occur over HTTP, and REST Assured's builder leaves
     * its internal header collection null in that case, which would make these tests
     * fail on an artifact of the test double rather than on the code under test.
     */
    private static Response withStatus(int status) {
        return new ResponseBuilder()
                .setStatusCode(status)
                .setBody("{}")
                .setHeader("Content-Type", "application/json")
                .build();
    }

    @Nested
    @DisplayName("x-amzn-RateLimit-Limit")
    class RateLimit {

        @Test
        @DisplayName("parses the documented decimal rate")
        void parsesDecimalRate() {
            assertEquals(0.0055d,
                    RateLimitHeader.rateLimit(withHeader("x-amzn-RateLimit-Limit", "0.0055")).orElseThrow(),
                    1e-9);
        }

        @Test
        @DisplayName("tolerates surrounding whitespace")
        void tolerauesWhitespace() {
            assertEquals(2.0d,
                    RateLimitHeader.rateLimit(withHeader("x-amzn-RateLimit-Limit", "  2.0  ")).orElseThrow(),
                    1e-9);
        }

        /**
         * Amazon documents this header as informational and not guaranteed on every
         * response, so absence is normal operation rather than an error.
         */
        @Test
        @DisplayName("is empty when the header is absent")
        void absentHeaderIsEmpty() {
            assertTrue(RateLimitHeader.rateLimit(withStatus(200)).isEmpty());
        }

        @ParameterizedTest(name = "\"{0}\" yields empty rather than throwing")
        @ValueSource(strings = {"", "   ", "not-a-number", "1.2.3", "0x10", "∞"})
        void malformedValuesYieldEmpty(String raw) {
            assertTrue(RateLimitHeader.rateLimit(withHeader("x-amzn-RateLimit-Limit", raw)).isEmpty(),
                    "A malformed rate header must not blow up a test run");
        }
    }

    @Nested
    @DisplayName("Retry-After, delay-seconds form")
    class RetryAfterSeconds {

        @Test
        @DisplayName("parses an integer as seconds")
        void parsesIntegerSeconds() {
            assertEquals(Duration.ofSeconds(30),
                    RateLimitHeader.retryAfter(withHeader("Retry-After", "30")).orElseThrow());
        }

        @Test
        @DisplayName("zero means retry immediately")
        void zeroIsHonoured() {
            assertEquals(Duration.ZERO,
                    RateLimitHeader.retryAfter(withHeader("Retry-After", "0")).orElseThrow());
        }

        /** A negative delay is nonsense; treating it as "no hint" beats sleeping backwards. */
        @Test
        @DisplayName("a negative delay is rejected")
        void negativeIsRejected() {
            assertTrue(RateLimitHeader.retryAfter(withHeader("Retry-After", "-5")).isEmpty());
        }

        @Test
        @DisplayName("a very large delay still parses, leaving the cap to the policy")
        void largeDelayParses() {
            assertEquals(Duration.ofSeconds(86_400),
                    RateLimitHeader.retryAfter(withHeader("Retry-After", "86400")).orElseThrow());
        }
    }

    /**
     * RFC 9110 permits an HTTP-date as well as delay-seconds. Handling only the
     * integer form is a real bug: it silently discards the server's instruction and
     * substitutes a guess, precisely when the service is under load.
     */
    @Nested
    @DisplayName("Retry-After, HTTP-date form")
    class RetryAfterHttpDate {

        @Test
        @DisplayName("a future date becomes the remaining wait")
        void futureDateBecomesDuration() {
            String httpDate = ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(120)
                    .format(DateTimeFormatter.RFC_1123_DATE_TIME);

            Duration wait = RateLimitHeader.retryAfter(withHeader("Retry-After", httpDate)).orElseThrow();

            assertTrue(wait.toSeconds() > 100 && wait.toSeconds() <= 120,
                    "Expected roughly 120s, got " + wait.toSeconds() + "s");
        }

        @Test
        @DisplayName("a past date means do not wait")
        void pastDateMeansNoWait() {
            String httpDate = ZonedDateTime.now(ZoneOffset.UTC).minusMinutes(5)
                    .format(DateTimeFormatter.RFC_1123_DATE_TIME);

            assertEquals(Duration.ZERO,
                    RateLimitHeader.retryAfter(withHeader("Retry-After", httpDate)).orElseThrow());
        }

        @ParameterizedTest(name = "\"{0}\" yields empty rather than throwing")
        @ValueSource(strings = {"", "   ", "later", "2026-09-05T10:00:00Z", "Tue, 99 Xyz 2026 99:99:99 GMT"})
        void unparseableValuesYieldEmpty(String raw) {
            assertTrue(RateLimitHeader.retryAfter(withHeader("Retry-After", raw)).isEmpty());
        }

        @Test
        @DisplayName("is empty when the header is absent")
        void absentHeaderIsEmpty() {
            assertTrue(RateLimitHeader.retryAfter(withStatus(429)).isEmpty());
        }
    }

    @Nested
    @DisplayName("request id and throttle classification")
    class RequestIdAndThrottling {

        @Test
        @DisplayName("the request id is exposed for support escalation")
        void requestIdIsRead() {
            assertEquals("abc-123",
                    RateLimitHeader.requestId(withHeader("x-amzn-RequestId", "abc-123")).orElseThrow());
        }

        @Test
        @DisplayName("a blank request id counts as absent")
        void blankRequestIdIsEmpty() {
            assertTrue(RateLimitHeader.requestId(withHeader("x-amzn-RequestId", "   ")).isEmpty());
        }

        /**
         * Only 429 is throttling. Classifying a 503 as throttled would send the caller
         * down the wrong recovery path — quota backoff instead of failover.
         */
        @Test
        @DisplayName("only 429 counts as throttled")
        void onlyTooManyRequestsIsThrottling() {
            assertAll(
                    () -> assertTrue(RateLimitHeader.isThrottled(withStatus(429))),
                    () -> assertFalse(RateLimitHeader.isThrottled(withStatus(200))),
                    () -> assertFalse(RateLimitHeader.isThrottled(withStatus(503))),
                    () -> assertFalse(RateLimitHeader.isThrottled(withStatus(403))));
        }
    }
}
