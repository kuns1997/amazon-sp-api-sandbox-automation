package com.portfolio.spapi.hooks;

import com.portfolio.spapi.auth.TokenCache;
import com.portfolio.spapi.config.ConfigManager;
import com.portfolio.spapi.context.TestContext;
import com.portfolio.spapi.support.Json;
import com.portfolio.spapi.support.Redact;
import com.portfolio.spapi.wiremock.WireMockLifecycle;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.Scenario;
import io.qameta.allure.Allure;
import io.restassured.RestAssured;
import io.restassured.config.HttpClientConfig;
import io.restassured.response.Response;
import org.junit.jupiter.api.Assumptions;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cross-cutting scenario lifecycle.
 *
 * <p>Hook ordering matters: lower {@code order} runs first for {@code @Before} and
 * last for {@code @After}, so the credential gate runs after the context is wired
 * but before any step executes, and the stub server is torn down after evidence has
 * been attached.
 */
public class Hooks {

    private static final AtomicBoolean BANNER_PRINTED = new AtomicBoolean(false);

    private final TestContext context;
    private final WireMockLifecycle wireMock;

    public Hooks(TestContext context, WireMockLifecycle wireMock) {
        this.context = context;
        this.wireMock = wireMock;
    }

    @Before(order = 0)
    public void configureHttpClient() {
        RestAssured.config = RestAssured.config().httpClient(HttpClientConfig.httpClientConfig()
                .setParam("http.connection.timeout", ConfigManager.get().connectTimeoutMs())
                .setParam("http.socket.timeout", ConfigManager.get().readTimeoutMs()));

        // Note: RestAssured.enableLoggingOfRequestAndResponseIfValidationFails() is
        // deliberately NOT used. It dumps every request header on failure, which would
        // print live x-amz-access-token values into CI logs and Allure reports.
        // The redacted attachments in attachEvidence() serve the same purpose safely.

        if (BANNER_PRINTED.compareAndSet(false, true)) {
            System.out.println(ConfigManager.get().describe());
        }
    }

    @Before(order = 10)
    public void rememberScenario(Scenario scenario) {
        context.startScenario(scenario);
    }

    /**
     * Gives every scenario an empty token cache and a zeroed call counter.
     *
     * <p>{@link TokenCache} is process-wide by design, but that makes any assertion of
     * the form "LWA was called once" depend on which scenarios ran first — the counter
     * would still hold another scenario's fetches, and the cached token would satisfy a
     * {@code Given ... is authenticated} step without calling LWA at all. Both produce
     * order-dependent passes, which is the worst kind of green.
     *
     * <p>The cost is one token call per scenario rather than one per run. That is the
     * right trade: scenario independence is worth more than a saved HTTP request, and
     * the cache still does its real job <em>within</em> a scenario, where several steps
     * reuse one token.
     */
    @Before(order = 15)
    public void isolateTokenCache() {
        TokenCache.invalidate();
        TokenCache.resetFetchCount();
    }

    /**
     * {@code @sandbox} scenarios talk to the real SP-API sandbox and therefore need
     * real LWA credentials. Without them the scenario is <em>skipped</em>, not
     * failed: a fresh clone with no {@code .env} should still produce a green run, so
     * that a genuine regression stands out instead of drowning in expected auth
     * failures.
     */
    @Before(value = "@sandbox", order = 20)
    public void requireSandboxCredentials() {
        ConfigManager config = ConfigManager.get();
        Assumptions.assumeTrue(config.hasLiveCredentials(), config::missingCredentialsMessage);
    }

    /**
     * {@code @wiremock} scenarios get their own server on an OS-assigned port, and
     * the scenario's base URL is redirected to it. Nothing reaches Amazon.
     */
    @Before(value = "@wiremock", order = 30)
    public void startStubServer() {
        String stubBaseUrl = wireMock.start();
        context.overrideBaseUrl(stubBaseUrl);
    }

    /**
     * Attaches the last response to the Allure report. Always on failure, so a red
     * CI build is diagnosable without a rerun; on success only when verbose logging
     * is enabled, to keep reports small.
     */
    @After(order = 100)
    public void attachEvidence(Scenario scenario) {
        if (context.isUsingStub()) {
            Allure.addAttachment("Endpoint", "text/plain",
                    "WireMock stub at " + context.baseUrl() + " (no traffic sent to Amazon)");
        }

        context.lastError().ifPresent(error -> Allure.addAttachment(
                "Expected failure", "text/plain",
                error.getClass().getName() + ": " + Redact.text(String.valueOf(error.getMessage()))));

        if (!context.hasResponse()) {
            return;
        }
        if (!scenario.isFailed() && !ConfigManager.get().logHttp()) {
            return;
        }
        Response response = context.lastResponse();

        Allure.addAttachment("HTTP status", "text/plain", String.valueOf(response.statusCode()));
        Allure.addAttachment("Response headers", "text/plain",
                Redact.text(response.getHeaders().toString()));
        Allure.addAttachment("Response body", "application/json",
                Json.pretty(response.getBody().asString()), ".json");

        String requestId = response.getHeader("x-amzn-RequestId");
        if (requestId != null) {
            Allure.addAttachment("Amazon x-amzn-RequestId", "text/plain", requestId);
        }
    }

    /** Attaches the retry trace whenever a scenario exercised the retry executor. */
    @After(order = 90)
    public void attachRetryTrace() {
        try {
            Allure.addAttachment("Retry trace", "text/plain", context.requireRetryExecutor().describe());
        } catch (IllegalStateException noRetryInThisScenario) {
            // Most scenarios never retry; nothing to attach.
        }
    }

    @After(order = 0)
    public void stopStubServer() {
        wireMock.stop();
    }
}
