package com.portfolio.spapi.auth;

import com.portfolio.spapi.config.ConfigManager;
import com.portfolio.spapi.support.Redact;
import io.restassured.RestAssured;
import io.restassured.config.HttpClientConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Login with Amazon (LWA) client.
 *
 * <p>Every SP-API call needs a short-lived access token in the
 * {@code x-amz-access-token} header. This class exchanges long-lived credentials
 * for that token via the two grants SP-API uses:
 *
 * <ul>
 *   <li>{@code refresh_token} &mdash; operations on a specific selling partner's data</li>
 *   <li>{@code client_credentials} &mdash; "grantless" operations, scoped rather than
 *       tied to a seller (e.g. Notifications)</li>
 * </ul>
 *
 * <p>The raw {@link #requestToken(Map)} entry point is deliberately public so
 * negative scenarios can send deliberately broken form bodies and assert on the
 * real error contract, rather than mocking what we assume it looks like.
 *
 * <p>No method here logs a token, a secret or a raw response body. LWA success
 * responses contain a live credential, so blanket request/response logging is not
 * an option; {@link #summarise(Response)} is used instead.
 */
public class LwaClient {

    private static final String GRANT_TYPE = "grant_type";
    private static final String REFRESH_TOKEN_GRANT = "refresh_token";
    private static final String CLIENT_CREDENTIALS_GRANT = "client_credentials";

    private final ConfigManager config;
    private final String tokenUrl;

    /**
     * Explicit credentials, or {@code null} to resolve them from configuration on
     * first use. Lazy on purpose: constructing a stub-backed client must not trigger
     * the {@code require()} that fails on a machine with no credentials configured.
     */
    private final LwaCredentials explicitCredentials;

    public LwaClient() {
        this(ConfigManager.get(), ConfigManager.get().lwaTokenUrl());
    }

    /** Overriding the URL lets negative and stub-backed scenarios point at WireMock. */
    public LwaClient(ConfigManager config, String tokenUrl) {
        this(config, tokenUrl, null);
    }

    /**
     * Full control over endpoint and credentials. The hermetic scenarios use this to
     * pair a WireMock endpoint with {@link LwaCredentials#stub()}, so they need no
     * real secrets and send none.
     */
    public LwaClient(ConfigManager config, String tokenUrl, LwaCredentials credentials) {
        this.config = config;
        this.tokenUrl = ConfigManager.requireLwaUrl(tokenUrl);
        this.explicitCredentials = credentials;
    }

    /** The credentials this client will use, resolved from config if not supplied. */
    public LwaCredentials credentials() {
        return explicitCredentials != null ? explicitCredentials : LwaCredentials.fromConfig(config);
    }

    // ---- Happy paths ------------------------------------------------------

    /** Exchanges the configured refresh token for an access token. */
    public AccessToken fetchToken() {
        Response response = requestToken(refreshTokenForm());
        if (response.statusCode() != 200) {
            throw new LwaException(
                    "LWA refused the refresh_token grant. " + summarise(response), response);
        }
        return parseToken(response);
    }

    /** Grantless flow: a scope-bound token with no selling partner attached. */
    public AccessToken fetchGrantlessToken(String scope) {
        LwaCredentials creds = credentials();
        Map<String, String> form = new LinkedHashMap<>();
        form.put(GRANT_TYPE, CLIENT_CREDENTIALS_GRANT);
        form.put("scope", scope);
        form.put("client_id", creds.clientId());
        form.put("client_secret", creds.clientSecret());

        Response response = requestToken(form);
        if (response.statusCode() != 200) {
            throw new LwaException(
                    "LWA refused the client_credentials grant for scope '" + scope + "'. "
                            + summarise(response), response);
        }
        return parseToken(response);
    }

    // ---- Raw access, for negative scenarios -------------------------------

    /**
     * Posts an arbitrary form body to the token endpoint and returns the response
     * untouched, however it failed. Callers assert on it.
     */
    public Response requestToken(Map<String, String> form) {
        RequestSpecification spec = RestAssured.given()
                .config(httpConfig())
                .contentType(ContentType.URLENC.withCharset("UTF-8"))
                .accept(ContentType.JSON)
                .formParams(new LinkedHashMap<>(form));

        Response response = spec.when().post(tokenUrl).andReturn();

        if (config.logHttp()) {
            System.out.println("[LWA] POST " + tokenUrl
                    + " grant_type=" + form.getOrDefault(GRANT_TYPE, "<absent>")
                    + " -> " + summarise(response));
        }
        return response;
    }

    /** The well-formed refresh-token body, so negative tests can mutate a copy. */
    public Map<String, String> refreshTokenForm() {
        return refreshTokenForm(credentials());
    }

    /**
     * A refresh-token body built from arbitrary credentials.
     *
     * <p>Negative scenarios pass a deliberately broken credential set here — an invalid
     * secret, say — so the suite asserts against the endpoint's real error contract
     * rather than a mocked-up guess at what it looks like.
     */
    public Map<String, String> refreshTokenForm(LwaCredentials creds) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put(GRANT_TYPE, REFRESH_TOKEN_GRANT);
        form.put("refresh_token", creds.refreshToken());
        form.put("client_id", creds.clientId());
        form.put("client_secret", creds.clientSecret());
        return form;
    }

    public String tokenUrl() {
        return tokenUrl;
    }

    // ---- Internals --------------------------------------------------------

    /**
     * Turns a successful token response into an {@link AccessToken}.
     *
     * <p>Public so a step can record the raw {@link Response} for status and schema
     * assertions and <em>then</em> convert it, instead of choosing between the two.
     *
     * @throws LwaException when the body carries no usable {@code access_token}
     */
    public AccessToken parseToken(Response response) {
        String value = response.jsonPath().getString("access_token");
        if (value == null || value.isBlank()) {
            throw new LwaException(
                    "LWA returned 200 but no access_token field. " + summarise(response), response);
        }
        Long expiresIn = response.jsonPath().getLong("expires_in");
        return AccessToken.issuedNow(
                value,
                response.jsonPath().getString("token_type"),
                expiresIn == null ? 3600L : expiresIn);
    }

    /**
     * A one-line, credential-free description of a response. Safe for logs,
     * assertion messages and Allure attachments.
     */
    public static String summarise(Response response) {
        String requestId = response.getHeader("x-amzn-RequestId");
        return "status=" + response.statusCode()
                + (requestId == null ? "" : ", requestId=" + requestId)
                + ", body=" + Redact.text(abbreviate(response.getBody().asString()));
    }

    private static String abbreviate(String body) {
        if (body == null) {
            return "<empty>";
        }
        return body.length() <= 500 ? body : body.substring(0, 500) + "...<truncated>";
    }

    private RestAssuredConfig httpConfig() {
        return RestAssured.config().httpClient(HttpClientConfig.httpClientConfig()
                .setParam("http.connection.timeout", config.connectTimeoutMs())
                .setParam("http.socket.timeout", config.readTimeoutMs()));
    }

    /** Thrown when the token endpoint refuses a grant we expected to succeed. */
    public static class LwaException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final transient Response response;

        public LwaException(String message, Response response) {
            super(message);
            this.response = response;
        }

        public Response response() {
            return response;
        }
    }
}
