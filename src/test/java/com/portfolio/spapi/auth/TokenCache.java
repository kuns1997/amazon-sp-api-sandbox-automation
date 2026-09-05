package com.portfolio.spapi.auth;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Process-wide access-token cache.
 *
 * <p>Deliberately static, unlike scenario state. An access token is a genuinely
 * shared, rate-limited resource: LWA throttles token requests, so fetching a fresh
 * one per scenario would make a long run fail for reasons that have nothing to do
 * with the code under test.
 *
 * <p>Tokens are refreshed {@link #REFRESH_SKEW} before they actually expire. Without
 * that margin a token that passes an {@code isExpired()} check can still expire
 * in flight, producing a 403 that looks like a permissions bug.
 */
public final class TokenCache {

    /** Refresh this long before real expiry, to survive clock skew and slow calls. */
    public static final Duration REFRESH_SKEW = Duration.ofSeconds(60);

    private static final Object LOCK = new Object();
    private static final AtomicInteger FETCH_COUNT = new AtomicInteger();

    private static volatile AccessToken cached;

    private TokenCache() {
    }

    /** Returns a valid token, fetching one only when there is no usable token. */
    public static AccessToken get(LwaClient client) {
        AccessToken snapshot = cached;
        if (isUsable(snapshot)) {
            return snapshot;
        }
        synchronized (LOCK) {
            if (!isUsable(cached)) {
                cached = client.fetchToken();
                FETCH_COUNT.incrementAndGet();
            }
            return cached;
        }
    }

    /** Forces the next {@link #get} to hit LWA. Used by token-lifecycle scenarios. */
    public static void invalidate() {
        synchronized (LOCK) {
            cached = null;
        }
    }

    /** How many times LWA has actually been called; lets tests assert on caching. */
    public static int fetchCount() {
        return FETCH_COUNT.get();
    }

    public static void resetFetchCount() {
        FETCH_COUNT.set(0);
    }

    private static boolean isUsable(AccessToken token) {
        return token != null && !token.expiresWithin(REFRESH_SKEW);
    }
}
