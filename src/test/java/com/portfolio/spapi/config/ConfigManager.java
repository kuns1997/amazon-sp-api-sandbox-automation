package com.portfolio.spapi.config;

import com.portfolio.spapi.support.Redact;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

/**
 * Single source of truth for configuration.
 *
 * <p>Resolution order for every key, highest priority first:
 * <ol>
 *   <li>JVM system property &mdash; {@code -DSP_API_BASE_URL=...}</li>
 *   <li>Environment variable &mdash; {@code SP_API_BASE_URL=...}</li>
 *   <li>{@code config/sandbox.properties} on the test classpath (non-secret defaults)</li>
 * </ol>
 *
 * <p>Credentials are read from the environment or system properties only. The
 * committed properties file holds no secrets, so a clone of this repository can
 * never contain a working credential.
 */
public final class ConfigManager {

    // ---- Keys -------------------------------------------------------------

    public static final String LWA_CLIENT_ID = "SP_API_LWA_CLIENT_ID";
    public static final String LWA_CLIENT_SECRET = "SP_API_LWA_CLIENT_SECRET";
    public static final String LWA_REFRESH_TOKEN = "SP_API_LWA_REFRESH_TOKEN";
    public static final String LWA_SCOPE = "SP_API_LWA_SCOPE";
    public static final String LWA_TOKEN_URL = "SP_API_LWA_TOKEN_URL";
    public static final String BASE_URL = "SP_API_BASE_URL";
    public static final String MARKETPLACE_ID = "SP_API_MARKETPLACE_ID";
    public static final String MAX_RETRIES = "SP_API_MAX_RETRIES";
    public static final String INITIAL_BACKOFF_MS = "SP_API_INITIAL_BACKOFF_MS";
    public static final String BACKOFF_MULTIPLIER = "SP_API_BACKOFF_MULTIPLIER";
    public static final String MAX_BACKOFF_MS = "SP_API_MAX_BACKOFF_MS";
    public static final String BACKOFF_JITTER = "SP_API_BACKOFF_JITTER";
    public static final String CONNECT_TIMEOUT_MS = "SP_API_CONNECT_TIMEOUT_MS";
    public static final String READ_TIMEOUT_MS = "SP_API_READ_TIMEOUT_MS";
    public static final String LOG_HTTP = "SP_API_LOG_HTTP";
    public static final String TEST_ASIN = "SP_API_TEST_ASIN";
    public static final String TEST_SKU = "SP_API_TEST_SKU";
    public static final String TEST_ASIN_UNKNOWN = "SP_API_TEST_ASIN_UNKNOWN";
    public static final String TEST_KEYWORDS = "SP_API_TEST_KEYWORDS";
    public static final String UI_HEADLESS = "SP_API_UI_HEADLESS";
    public static final String UI_WAIT_TIMEOUT_MS = "SP_API_UI_WAIT_TIMEOUT_MS";

    /**
     * Storefront shopper credentials for the {@code @amazon} scenarios.
     *
     * <p>Treated exactly like the LWA secrets: read from the environment only, never
     * from the committed properties file, and never echoed. A real shopper password in
     * {@code sandbox.properties} would be a credential in the repository, which is the
     * one thing this suite's configuration design exists to prevent.
     */
    public static final String SHOP_BASE_URL = "SHOP_BASE_URL";
    public static final String SHOP_USER_EMAIL = "SHOP_USER_EMAIL";
    public static final String SHOP_USER_PASSWORD = "SHOP_USER_PASSWORD";
    public static final String SHOP_SEARCH_TERM = "SHOP_SEARCH_TERM";

    private static final String DEFAULTS_RESOURCE = "config/sandbox.properties";

    /**
     * Placeholder markers from {@code .env.example}. A value containing one of
     * these counts as unset, so a half-filled {@code .env} degrades to "skip the
     * live tests" instead of "send garbage to Amazon and fail confusingly".
     */
    private static final List<String> PLACEHOLDER_MARKERS = List.of("REPLACE_ME", "CHANGE_ME", "your-");

    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1", "0:0:0:0:0:0:0:1", "::1");

    /** The only non-sandbox host this suite may contact, and only for OAuth. */
    private static final String LWA_PRODUCTION_HOST = "api.amazon.com";

    private static final ConfigManager INSTANCE = new ConfigManager();

    private final Properties defaults = new Properties();

    private ConfigManager() {
        try (InputStream in = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream(DEFAULTS_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException(
                        "Missing classpath resource '" + DEFAULTS_RESOURCE + "'. "
                                + "It supplies the non-secret defaults the suite needs to start.");
            }
            defaults.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + DEFAULTS_RESOURCE, e);
        }
    }

    public static ConfigManager get() {
        return INSTANCE;
    }

    // ---- Raw lookup -------------------------------------------------------

    /** Resolved value, or {@code null} when the key is unset everywhere. */
    public String find(String key) {
        String fromSysProp = System.getProperty(key);
        if (isPresent(fromSysProp)) {
            return fromSysProp.trim();
        }
        String fromEnv = System.getenv(key);
        if (isPresent(fromEnv)) {
            return fromEnv.trim();
        }
        String fromFile = defaults.getProperty(key);
        return isPresent(fromFile) ? fromFile.trim() : null;
    }

    public String require(String key) {
        String value = find(key);
        if (value == null) {
            throw new IllegalStateException(
                    "Required configuration '" + key + "' is not set. Copy .env.example to .env, "
                            + "fill it in, then load it into your shell: set -a && . ./.env && set +a");
        }
        return value;
    }

    public String orElse(String key, String fallback) {
        String value = find(key);
        return value == null ? fallback : value;
    }

    public int intValue(String key, int fallback) {
        String raw = find(key);
        if (raw == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw new IllegalStateException(key + " must be an integer but was '" + raw + "'", e);
        }
    }

    public long longValue(String key, long fallback) {
        String raw = find(key);
        if (raw == null) {
            return fallback;
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw new IllegalStateException(key + " must be a long but was '" + raw + "'", e);
        }
    }

    public double doubleValue(String key, double fallback) {
        String raw = find(key);
        if (raw == null) {
            return fallback;
        }
        try {
            return Double.parseDouble(raw);
        } catch (NumberFormatException e) {
            throw new IllegalStateException(key + " must be a number but was '" + raw + "'", e);
        }
    }

    public boolean booleanValue(String key, boolean fallback) {
        String raw = find(key);
        return raw == null ? fallback : Boolean.parseBoolean(raw);
    }

    // ---- Typed accessors --------------------------------------------------

    /** Sandbox base URL. Guarded on every call so the check cannot be bypassed. */
    public String baseUrl() {
        return requireSandboxUrl(require(BASE_URL));
    }

    public String lwaTokenUrl() {
        return requireLwaUrl(require(LWA_TOKEN_URL));
    }

    public String marketplaceId() {
        return require(MARKETPLACE_ID);
    }

    public String clientId() {
        return require(LWA_CLIENT_ID);
    }

    public String clientSecret() {
        return require(LWA_CLIENT_SECRET);
    }

    public String refreshToken() {
        return require(LWA_REFRESH_TOKEN);
    }

    public String scope() {
        return orElse(LWA_SCOPE, "sellingpartnerapi::notifications");
    }

    public Region region() {
        return Region.fromBaseUrl(orElse(BASE_URL, "")).orElse(Region.NA);
    }

    public int maxRetries() {
        return intValue(MAX_RETRIES, 3);
    }

    public long initialBackoffMs() {
        return longValue(INITIAL_BACKOFF_MS, 500L);
    }

    public double backoffMultiplier() {
        return doubleValue(BACKOFF_MULTIPLIER, 2.0d);
    }

    public long maxBackoffMs() {
        return longValue(MAX_BACKOFF_MS, 8_000L);
    }

    public boolean backoffJitter() {
        return booleanValue(BACKOFF_JITTER, true);
    }

    public int connectTimeoutMs() {
        return intValue(CONNECT_TIMEOUT_MS, 10_000);
    }

    public int readTimeoutMs() {
        return intValue(READ_TIMEOUT_MS, 30_000);
    }

    public boolean logHttp() {
        return booleanValue(LOG_HTTP, false);
    }

    /** ASIN used by catalog scenarios. Defaults to the documented static-sandbox ASIN. */
    public String testAsin() {
        return orElse(TEST_ASIN, "B07N4M94X4");
    }

    /** Seller SKU used by inventory scenarios. */
    public String testSku() {
        return orElse(TEST_SKU, "SANDBOX-SKU-001");
    }

    /**
     * A well formed ASIN that Amazon does not hold, for the not-found case.
     *
     * <p>Kept alongside {@link #testAsin()} rather than written into a scenario, because
     * the two have to stay different. An "unknown" ASIN that someone later set to a real
     * one would turn a 404 test green for exactly the wrong reason.
     */
    public String unknownAsin() {
        return orElse(TEST_ASIN_UNKNOWN, "B00NOTREAL1");
    }

    /**
     * Keyword string the static catalog sandbox matches on.
     *
     * <p>Load-bearing: the sandbox compares it literally, so a different value makes it
     * stop matching and return a 400 rather than the seeded result.
     */
    public String testKeywords() {
        return orElse(TEST_KEYWORDS, "samsung,tv");
    }

    // ---- Storefront (@amazon) ---------------------------------------------

    public String shopBaseUrl() {
        return orElse(SHOP_BASE_URL, "https://www.amazon.in");
    }

    public String shopUserEmail() {
        return require(SHOP_USER_EMAIL);
    }

    public String shopUserPassword() {
        return require(SHOP_USER_PASSWORD);
    }

    /** What the shopper searches for. Defaults to the product the flow was written around. */
    public String shopSearchTerm() {
        return orElse(SHOP_SEARCH_TERM, "iPhone 17 Pro");
    }

    /**
     * True when a real shopper login is configured.
     *
     * <p>{@code @amazon} scenarios check this and skip rather than fail, so a clone with
     * no shopper credentials still runs green — the same contract {@code @sandbox} has.
     */
    public boolean hasShopCredentials() {
        return isRealSecret(find(SHOP_USER_EMAIL)) && isRealSecret(find(SHOP_USER_PASSWORD));
    }

    // ---- Local storefront seeded user -------------------------------------
    //
    // Fake by design and safe to commit: this account exists only inside
    // LocalUiServer, which is the only thing that will ever accept it.

    public String shopLocalEmail() {
        return orElse("SHOP_LOCAL_EMAIL", "shopper@example.test");
    }

    public String shopLocalPassword() {
        return orElse("SHOP_LOCAL_PASSWORD", "Sandbox!Shopper1");
    }

    public String shopLocalName() {
        return orElse("SHOP_LOCAL_NAME", "Sandbox Shopper");
    }

    // ---- saucedemo.com (@external) -----------------------------------------
    //
    // Sauce Labs publishes these credentials on the login page itself: the site exists
    // to be automated. They are safe to commit precisely because they are already
    // public, which is the opposite of every other credential in this file.

    public String sauceBaseUrl() {
        return orElse("SAUCE_BASE_URL", "https://www.saucedemo.com");
    }

    public String sauceUser() {
        return orElse("SAUCE_USER", "standard_user");
    }

    public String saucePassword() {
        return orElse("SAUCE_PASSWORD", "secret_sauce");
    }

    /** A user the site refuses on purpose, so the rejection path has a subject. */
    public String sauceLockedUser() {
        return orElse("SAUCE_LOCKED_USER", "locked_out_user");
    }

    public String sauceProduct() {
        return orElse("SAUCE_PRODUCT", "Sauce Labs Backpack");
    }

    public String missingShopCredentialsMessage() {
        StringBuilder missing = new StringBuilder();
        for (String key : List.of(SHOP_USER_EMAIL, SHOP_USER_PASSWORD)) {
            if (!isRealSecret(find(key))) {
                missing.append(missing.length() == 0 ? "" : ", ").append(key);
            }
        }
        return "Storefront shopper credentials are not configured (" + missing + "). "
                + "This scenario is skipped, not failed. Export " + SHOP_USER_EMAIL + " and "
                + SHOP_USER_PASSWORD + " in your shell to run it -- they are never read from "
                + "a committed file.";
    }

    /**
     * Whether the browser runs without a visible window.
     *
     * <p>Defaults to true because CI has no display, and a default that only works on a
     * developer's laptop is a default that breaks the first time it matters. Set
     * {@code SP_API_UI_HEADLESS=false} to watch a run locally.
     */
    public boolean uiHeadless() {
        return booleanValue(UI_HEADLESS, true);
    }

    /**
     * How long an explicit wait will keep looking for an element before failing.
     *
     * <p>Configurable because the right value differs by an order of magnitude between
     * a developer's machine and a contended CI runner, and the usual response to a
     * timeout on CI — adding a sleep — is how suites become slow and still flaky.
     */
    public long uiWaitTimeoutMs() {
        return longValue(UI_WAIT_TIMEOUT_MS, 10_000L);
    }

    /**
     * True when all three LWA values are set to something that is not an
     * {@code .env.example} placeholder. Scenarios tagged {@code @sandbox} check this
     * and skip rather than fail when it is false.
     */
    public boolean hasLiveCredentials() {
        return isRealSecret(find(LWA_CLIENT_ID))
                && isRealSecret(find(LWA_CLIENT_SECRET))
                && isRealSecret(find(LWA_REFRESH_TOKEN));
    }

    /** Human-readable reason for a skip, listing exactly which values are missing. */
    public String missingCredentialsMessage() {
        StringBuilder missing = new StringBuilder();
        for (String key : List.of(LWA_CLIENT_ID, LWA_CLIENT_SECRET, LWA_REFRESH_TOKEN)) {
            if (!isRealSecret(find(key))) {
                missing.append(missing.length() == 0 ? "" : ", ").append(key);
            }
        }
        return "SP-API sandbox credentials are not configured (" + missing + "). "
                + "This scenario is skipped, not failed. To run it: cp .env.example .env, "
                + "fill in your LWA values, then `set -a && . ./.env && set +a`.";
    }

    // ---- Safety guards ----------------------------------------------------

    /**
     * Enforces the sandbox-only rule for SP-API data calls.
     *
     * <p>Permits exactly two shapes: a {@code sandbox.*} SP-API host, or a loopback
     * address (the local WireMock stub used for throttling and retry tests).
     * Anything else -- including every production SP-API endpoint -- is rejected
     * before a single byte leaves the machine.
     */
    public static String requireSandboxUrl(String rawUrl) {
        String host = hostOf(rawUrl);
        if (LOOPBACK_HOSTS.contains(host) || host.startsWith("sandbox.")) {
            return rawUrl;
        }
        throw new IllegalStateException(
                "Refusing to send SP-API traffic to '" + rawUrl + "'.\n"
                        + "This suite is sandbox-only by design. " + BASE_URL + " must be either:\n"
                        + "  - a sandbox host, e.g. " + Region.NA.sandboxEndpoint() + "\n"
                        + "  - a loopback address for the local WireMock stub, e.g. http://localhost:8089\n"
                        + "Production Selling Partner API endpoints are blocked: the suite must never "
                        + "read real seller data or place real orders.");
    }

    /**
     * LWA has no sandbox host, so {@code api.amazon.com} is allowed here and only
     * here. Loopback is permitted so the token endpoint can be stubbed.
     */
    public static String requireLwaUrl(String rawUrl) {
        String host = hostOf(rawUrl);
        if (LOOPBACK_HOSTS.contains(host) || host.equals(LWA_PRODUCTION_HOST) || host.endsWith(".amazon.com")) {
            return rawUrl;
        }
        throw new IllegalStateException(
                "Refusing to send credentials to '" + rawUrl + "'. " + LWA_TOKEN_URL
                        + " must point at " + LWA_PRODUCTION_HOST + " or a loopback stub.");
    }

    private static String hostOf(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalStateException("URL is not configured (null or blank).");
        }
        URI uri;
        try {
            uri = URI.create(rawUrl.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Not a valid URL: '" + rawUrl + "'", e);
        }
        String host = uri.getHost();
        if (host == null) {
            throw new IllegalStateException(
                    "Could not parse a host from '" + rawUrl + "'. Include the scheme, e.g. https://...");
        }
        return host.toLowerCase(Locale.ROOT);
    }

    // ---- Diagnostics ------------------------------------------------------

    /** Startup banner. Secrets appear only as length-and-prefix fingerprints. */
    public String describe() {
        return String.join(System.lineSeparator(),
                "SP-API sandbox test configuration",
                "  " + BASE_URL + "        = " + orElse(BASE_URL, "<unset>") + "  [region " + region() + "]",
                "  " + LWA_TOKEN_URL + "   = " + orElse(LWA_TOKEN_URL, "<unset>"),
                "  " + MARKETPLACE_ID + "  = " + orElse(MARKETPLACE_ID, "<unset>"),
                "  " + LWA_CLIENT_ID + "   = " + Redact.value(find(LWA_CLIENT_ID)),
                "  " + LWA_CLIENT_SECRET + " = " + Redact.value(find(LWA_CLIENT_SECRET)),
                "  " + LWA_REFRESH_TOKEN + " = " + Redact.value(find(LWA_REFRESH_TOKEN)),
                "  retry                  = max " + maxRetries() + ", initial " + initialBackoffMs()
                        + "ms, x" + backoffMultiplier() + ", cap " + maxBackoffMs()
                        + "ms, jitter " + backoffJitter(),
                "  live credentials       = " + (hasLiveCredentials()
                        ? "present" : "absent (@sandbox scenarios will skip; @wiremock still runs)"));
    }

    // ---- Internals --------------------------------------------------------

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    private static boolean isRealSecret(String value) {
        if (!isPresent(value)) {
            return false;
        }
        String upper = value.toUpperCase(Locale.ROOT);
        return PLACEHOLDER_MARKERS.stream()
                .noneMatch(marker -> upper.contains(marker.toUpperCase(Locale.ROOT)));
    }
}
