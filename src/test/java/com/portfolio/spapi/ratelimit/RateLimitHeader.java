package com.portfolio.spapi.ratelimit;

import io.restassured.response.Response;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/**
 * Reads the throttling metadata SP-API puts on its responses.
 *
 * <p>Three headers matter:
 *
 * <ul>
 *   <li>{@code x-amzn-RateLimit-Limit} — the operation's allowed request rate, as a
 *       decimal requests-per-second. Amazon documents it as informational and
 *       explicitly not guaranteed on every response, so code that requires it to be
 *       present will break; every accessor here returns an {@link Optional}.</li>
 *   <li>{@code Retry-After} — how long to wait after a 429. When the server tells
 *       you how long to wait, honouring it beats any backoff formula, because the
 *       formula is guessing and the server is not.</li>
 *   <li>{@code x-amzn-RequestId} — the only useful thing to quote when asking
 *       Amazon why a call failed.</li>
 * </ul>
 */
public final class RateLimitHeader {

    public static final String RATE_LIMIT = "x-amzn-RateLimit-Limit";
    public static final String RETRY_AFTER = "Retry-After";
    public static final String REQUEST_ID = "x-amzn-RequestId";

    private RateLimitHeader() {
    }

    /** Advertised requests-per-second, when the response carries it. */
    public static Optional<Double> rateLimit(Response response) {
        String raw = response.getHeader(RATE_LIMIT);
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Double.parseDouble(raw.trim()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /**
     * Parses {@code Retry-After}, which RFC 9110 allows in two forms: delay-seconds
     * or an HTTP date. Handling only the integer form is a real bug that surfaces
     * as an ignored backoff hint under load.
     */
    public static Optional<Duration> retryAfter(Response response) {
        String raw = response.getHeader(RETRY_AFTER);
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String value = raw.trim();

        try {
            long seconds = Long.parseLong(value);
            return seconds < 0 ? Optional.empty() : Optional.of(Duration.ofSeconds(seconds));
        } catch (NumberFormatException ignored) {
            // Not delay-seconds; fall through to the HTTP-date form.
        }

        try {
            ZonedDateTime until = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME);
            Duration wait = Duration.between(ZonedDateTime.now(until.getZone()), until);
            return wait.isNegative() ? Optional.of(Duration.ZERO) : Optional.of(wait);
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    public static Optional<String> requestId(Response response) {
        return Optional.ofNullable(response.getHeader(REQUEST_ID))
                .filter(id -> !id.isBlank());
    }

    /** True when the status means "you are being throttled", not "you are wrong". */
    public static boolean isThrottled(Response response) {
        return response.statusCode() == 429;
    }
}
