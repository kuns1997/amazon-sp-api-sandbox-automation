package com.portfolio.spapi.context;

import com.portfolio.spapi.auth.AccessToken;
import com.portfolio.spapi.auth.LwaClient;
import com.portfolio.spapi.config.ConfigManager;
import com.portfolio.spapi.resilience.RetryableExecutor;
import io.cucumber.java.Scenario;
import io.restassured.response.Response;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * State for a single scenario.
 *
 * <p>PicoContainer creates one instance per scenario and constructor-injects it into
 * every step-definition class that asks for it, so unrelated scenarios cannot see
 * each other's responses. Static mutable state would work fine until the day
 * parallel execution is switched on, and then fail intermittently — which is the
 * worst possible failure mode for a test suite.
 *
 * <p>The one deliberate exception is the access-token cache, which is process-wide
 * on purpose (see {@link com.portfolio.spapi.auth.TokenCache}).
 */
public class TestContext {

    private final ConfigManager config = ConfigManager.get();
    private final Map<String, Object> bag = new LinkedHashMap<>();

    private Scenario scenario;
    private LwaClient lwaClient;
    private AccessToken accessToken;

    /**
     * When set, this exact string is sent as {@code x-amz-access-token} instead of a
     * real token. Negative scenarios use it to send malformed, expired or empty
     * credentials without touching the cache.
     */
    private String rawTokenOverride;
    private boolean omitTokenHeader;

    /** Points SP-API calls at the local WireMock stub instead of the sandbox. */
    private String baseUrlOverride;

    private Response lastResponse;
    private Throwable lastError;
    private RetryableExecutor retryExecutor;

    // ---- Scenario ---------------------------------------------------------

    public void startScenario(Scenario scenario) {
        this.scenario = scenario;
    }

    public Scenario scenario() {
        return scenario;
    }

    public String scenarioName() {
        return scenario == null ? "<unknown scenario>" : scenario.getName();
    }

    public ConfigManager config() {
        return config;
    }

    // ---- Auth -------------------------------------------------------------

    public LwaClient lwaClient() {
        if (lwaClient == null) {
            lwaClient = new LwaClient();
        }
        return lwaClient;
    }

    public void useLwaClient(LwaClient client) {
        this.lwaClient = client;
    }

    public void setAccessToken(AccessToken token) {
        this.accessToken = token;
        this.rawTokenOverride = null;
        this.omitTokenHeader = false;
    }

    public Optional<AccessToken> accessToken() {
        return Optional.ofNullable(accessToken);
    }

    public AccessToken requireAccessToken() {
        return accessToken().orElseThrow(() -> new IllegalStateException(
                "No access token in scope. A Given step must obtain one before this step runs."));
    }

    /** Sends {@code raw} verbatim as the credential, however invalid it is. */
    public void overrideTokenWith(String raw) {
        this.rawTokenOverride = raw;
        this.omitTokenHeader = false;
    }

    /** Sends the request with no {@code x-amz-access-token} header at all. */
    public void omitTokenHeader() {
        this.omitTokenHeader = true;
        this.rawTokenOverride = null;
    }

    /**
     * Drops the credential entirely — the logout path.
     *
     * <p>The flag matters as much as nulling the token: it makes the omission
     * explicit, so a later request cannot silently fall back to a cached token and
     * make a logout test pass for the wrong reason.
     */
    public void clearAccessToken() {
        this.accessToken = null;
        this.rawTokenOverride = null;
        this.omitTokenHeader = true;
    }

    /**
     * The credential to put on the wire: an override if one was set, otherwise the
     * real token, or empty when the header should be left off entirely.
     */
    public Optional<String> tokenHeaderValue() {
        if (omitTokenHeader) {
            return Optional.empty();
        }
        if (rawTokenOverride != null) {
            return Optional.of(rawTokenOverride);
        }
        return accessToken().map(AccessToken::value);
    }

    // ---- Endpoint ---------------------------------------------------------

    public void overrideBaseUrl(String baseUrl) {
        this.baseUrlOverride = ConfigManager.requireSandboxUrl(baseUrl);
    }

    /** Sandbox base URL, unless a scenario redirected it to the local stub. */
    public String baseUrl() {
        return baseUrlOverride != null ? baseUrlOverride : config.baseUrl();
    }

    public boolean isUsingStub() {
        return baseUrlOverride != null;
    }

    // ---- Responses --------------------------------------------------------

    public void setLastResponse(Response response) {
        this.lastResponse = response;
    }

    public Response lastResponse() {
        if (lastResponse == null) {
            throw new IllegalStateException(
                    "No response recorded yet. A When step must make a request before this step runs.");
        }
        return lastResponse;
    }

    public boolean hasResponse() {
        return lastResponse != null;
    }

    // ---- Failures we expected -----------------------------------------------

    /**
     * The exception a request threw, when throwing <em>is</em> the expected
     * outcome — a socket timeout, for instance. Recording it rather than letting it
     * propagate is what lets a scenario assert "this timed out" instead of just
     * failing.
     */
    public void setLastError(Throwable error) {
        this.lastError = error;
    }

    public Optional<Throwable> lastError() {
        return Optional.ofNullable(lastError);
    }

    public Throwable requireLastError() {
        return lastError().orElseThrow(() -> new IllegalStateException(
                "Expected the previous step to have failed, but no exception was recorded."));
    }

    // ---- Retry bookkeeping ---------------------------------------------------

    public void setRetryExecutor(RetryableExecutor executor) {
        this.retryExecutor = executor;
    }

    public RetryableExecutor requireRetryExecutor() {
        if (retryExecutor == null) {
            throw new IllegalStateException(
                    "No retry executor in scope. A When step must run a retrying call first.");
        }
        return retryExecutor;
    }

    // ---- Free-form handoff between steps ----------------------------------

    public void put(String key, Object value) {
        bag.put(key, value);
    }

    @SuppressWarnings("unchecked")
    public <T> T get(String key, Class<T> type) {
        Object value = bag.get(key);
        if (value == null) {
            throw new IllegalStateException(
                    "Nothing stored under '" + key + "'. Known keys: " + bag.keySet());
        }
        if (!type.isInstance(value)) {
            throw new IllegalStateException(
                    "'" + key + "' holds a " + value.getClass().getSimpleName()
                            + ", not a " + type.getSimpleName());
        }
        return (T) value;
    }

    public Optional<Object> find(String key) {
        return Optional.ofNullable(bag.get(key));
    }

    public boolean has(String key) {
        return bag.containsKey(key);
    }
}
