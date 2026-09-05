package com.portfolio.spapi.clients;

import com.portfolio.spapi.config.ConfigManager;
import com.portfolio.spapi.context.TestContext;
import io.restassured.RestAssured;
import io.restassured.config.HttpClientConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Base class for every Selling Partner API client.
 *
 * <p>Owns the three things that must be identical on every call, and are easy to
 * get subtly wrong if each client builds its own request:
 *
 * <ul>
 *   <li>the {@code x-amz-access-token} header, taken from the seller session so
 *       that a logged-out session sends <em>no</em> credential header at all;</li>
 *   <li>the sandbox-host guard, re-checked per request rather than once at
 *       startup;</li>
 *   <li>recording the response on the scenario context so shared assertion steps
 *       and Allure attachments can find it.</li>
 * </ul>
 *
 * <p>Note that SP-API authenticates with {@code x-amz-access-token}, not
 * {@code Authorization}. The SigV4/IAM signing requirement was removed in 2023, so
 * there is no {@code Authorization} header on a normal call — which is why the
 * logout scenarios assert that <em>both</em> headers are absent.
 */
public class SpApiClient {

    public static final String TOKEN_HEADER = "x-amz-access-token";
    public static final String REQUEST_ID_HEADER = "x-amzn-RequestId";
    public static final String RATE_LIMIT_HEADER = "x-amzn-RateLimit-Limit";

    protected final TestContext context;
    protected final ConfigManager config;

    public SpApiClient(TestContext context) {
        this.context = context;
        this.config = context.config();
    }

    // ---- Request building -------------------------------------------------

    /**
     * A request spec pointed at the current base URL, carrying the session's
     * credential if there is one.
     */
    protected RequestSpecification request() {
        String baseUri = ConfigManager.requireSandboxUrl(context.baseUrl());

        RequestSpecification spec = RestAssured.given()
                .config(httpConfig())
                .baseUri(baseUri)
                .accept(ContentType.JSON);

        context.tokenHeaderValue().ifPresent(token -> spec.header(TOKEN_HEADER, token));
        return spec;
    }

    /** Issues a GET and records the response for the shared assertion steps. */
    public Response get(String path, Map<String, ?> queryParams) {
        RequestSpecification spec = request();
        if (queryParams != null && !queryParams.isEmpty()) {
            spec.queryParams(new LinkedHashMap<>(queryParams));
        }
        return record(spec.when().get(path).andReturn());
    }

    public Response get(String path) {
        return get(path, Map.of());
    }

    /**
     * Issues a GET without recording it. Used by the retry executor, which makes
     * several attempts and records only the final outcome.
     */
    public Response getWithoutRecording(String path, Map<String, ?> queryParams) {
        RequestSpecification spec = request();
        if (queryParams != null && !queryParams.isEmpty()) {
            spec.queryParams(new LinkedHashMap<>(queryParams));
        }
        return spec.when().get(path).andReturn();
    }

    protected Response record(Response response) {
        context.setLastResponse(response);
        return response;
    }

    private RestAssuredConfig httpConfig() {
        return RestAssured.config().httpClient(HttpClientConfig.httpClientConfig()
                .setParam("http.connection.timeout", config.connectTimeoutMs())
                .setParam("http.socket.timeout", config.readTimeoutMs()));
    }
}
