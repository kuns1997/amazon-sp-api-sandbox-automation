package com.portfolio.spapi.auth;

import com.portfolio.spapi.support.Redact;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * An LWA access token together with the moment it stops being usable.
 *
 * <p>LWA returns a relative {@code expires_in} in seconds; this class converts it
 * once, at issue time, into an absolute {@link Instant}. Keeping the relative form
 * around is how caches end up serving tokens that expired minutes ago.
 */
public final class AccessToken {

    private final String value;
    private final String tokenType;
    private final Instant issuedAt;
    private final Instant expiresAt;

    private AccessToken(String value, String tokenType, Instant issuedAt, Instant expiresAt) {
        this.value = Objects.requireNonNull(value, "access token value");
        this.tokenType = tokenType == null ? "bearer" : tokenType;
        this.issuedAt = Objects.requireNonNull(issuedAt, "issuedAt");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
    }

    public static AccessToken issuedNow(String value, String tokenType, long expiresInSeconds) {
        Instant now = Instant.now();
        return new AccessToken(value, tokenType, now, now.plusSeconds(expiresInSeconds));
    }

    /** Builds a token that is already past its expiry, for negative-path tests. */
    public static AccessToken alreadyExpired(String value) {
        Instant now = Instant.now();
        return new AccessToken(value, "bearer", now.minusSeconds(3600), now.minusSeconds(1));
    }

    /** The raw value for the {@code x-amz-access-token} header. Never logged. */
    public String value() {
        return value;
    }

    public String tokenType() {
        return tokenType;
    }

    public Instant issuedAt() {
        return issuedAt;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public boolean isExpired() {
        return !Instant.now().isBefore(expiresAt);
    }

    /** True when the token expires within {@code skew} from now, or has already. */
    public boolean expiresWithin(Duration skew) {
        return Instant.now().plus(skew).isAfter(expiresAt);
    }

    public Duration remainingLifetime() {
        Duration remaining = Duration.between(Instant.now(), expiresAt);
        return remaining.isNegative() ? Duration.ZERO : remaining;
    }

    @Override
    public String toString() {
        return "AccessToken{type=" + tokenType
                + ", value=" + Redact.value(value)
                + ", expiresAt=" + expiresAt
                + ", remaining=" + remainingLifetime().toSeconds() + "s}";
    }
}
