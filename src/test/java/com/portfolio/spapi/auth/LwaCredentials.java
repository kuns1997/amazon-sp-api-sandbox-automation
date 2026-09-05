package com.portfolio.spapi.auth;

import com.portfolio.spapi.config.ConfigManager;
import com.portfolio.spapi.support.Redact;

/**
 * The three long-lived values LWA needs to mint an access token.
 *
 * <p>Existing to make {@link LwaClient} independent of {@link ConfigManager}. That
 * matters for one specific reason: the hermetic {@code @wiremock} scenarios must run
 * on a machine with no {@code .env} at all, and every config accessor for a
 * credential is {@code require()} — it throws when unset. A client that reached
 * straight into config could therefore never be pointed at a stub without first
 * planting fake credentials in the environment, which is global mutable state leaking
 * across scenarios.
 *
 * <p>Passing credentials in instead keeps the stub path honest: {@link #stub()}
 * supplies obviously-fake values that only ever travel to localhost.
 */
public record LwaCredentials(String clientId, String clientSecret, String refreshToken) {

    public LwaCredentials {
        requireUsable(clientId, "clientId");
        requireUsable(clientSecret, "clientSecret");
        requireUsable(refreshToken, "refreshToken");
    }

    /**
     * Real credentials from configuration.
     *
     * <p>Resolved on demand rather than at client construction, so building a client
     * for a stubbed endpoint never triggers the {@code require()} that would fail on a
     * machine without credentials.
     */
    public static LwaCredentials fromConfig(ConfigManager config) {
        return new LwaCredentials(config.clientId(), config.clientSecret(), config.refreshToken());
    }

    /**
     * Fake credentials for a stubbed token endpoint.
     *
     * <p>Deliberately self-describing: if one of these ever appears in a log or a CI
     * report, it is immediately obvious that it is not a real secret and that no
     * rotation is needed.
     */
    public static LwaCredentials stub() {
        return new LwaCredentials(
                "amzn1.application-oa2-client.STUB-NOT-A-REAL-CLIENT-ID",
                "STUB-NOT-A-REAL-CLIENT-SECRET",
                "Atzr|STUB-NOT-A-REAL-REFRESH-TOKEN");
    }

    /** This credential set with a deliberately broken client secret. */
    public LwaCredentials withClientSecret(String replacement) {
        return new LwaCredentials(clientId, replacement, refreshToken);
    }

    /** This credential set with a deliberately broken refresh token. */
    public LwaCredentials withRefreshToken(String replacement) {
        return new LwaCredentials(clientId, clientSecret, replacement);
    }

    private static void requireUsable(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("LWA " + field + " must not be null or blank");
        }
    }

    /** Never prints a secret; fingerprints only. */
    @Override
    public String toString() {
        return "LwaCredentials{clientId=" + Redact.value(clientId)
                + ", clientSecret=" + Redact.value(clientSecret)
                + ", refreshToken=" + Redact.value(refreshToken) + "}";
    }
}
