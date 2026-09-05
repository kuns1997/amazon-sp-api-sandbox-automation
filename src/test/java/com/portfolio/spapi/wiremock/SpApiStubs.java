package com.portfolio.spapi.wiremock;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.portfolio.spapi.config.SandboxCase;
import com.portfolio.spapi.support.Fixtures;

import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;

/**
 * Stub definitions that reproduce SP-API failure modes on demand.
 *
 * <p>Every error body here uses Amazon's real envelope —
 * {@code {"errors":[{"code","message","details"}]}} — so the same
 * {@code sp-api-error.schema.json} validates both a stubbed failure and a real one.
 * A stub that returns a plausible-looking but differently-shaped error would let a
 * parsing bug through, which defeats the point of stubbing at all.
 *
 * <p>The multi-response stubs use WireMock's scenario state, which is what makes
 * "fail twice, then succeed" deterministic rather than a race.
 */
public final class SpApiStubs {

    // Real SP-API error envelopes, quoted from the documented shapes.
    public static final String ERROR_401 =
            "{\"errors\":[{\"code\":\"Unauthorized\","
                    + "\"message\":\"Access token is missing in the request header.\","
                    + "\"details\":\"\"}]}";

    public static final String ERROR_403 =
            "{\"errors\":[{\"code\":\"Unauthorized\","
                    + "\"message\":\"Access to requested resource is denied.\","
                    + "\"details\":\"\"}]}";

    public static final String ERROR_400 =
            "{\"errors\":[{\"code\":\"InvalidInput\","
                    + "\"message\":\"Invalid input. Please verify your request parameters.\","
                    + "\"details\":\"\"}]}";

    public static final String ERROR_404 =
            "{\"errors\":[{\"code\":\"NotFound\","
                    + "\"message\":\"The resource specified does not exist.\","
                    + "\"details\":\"\"}]}";

    public static final String ERROR_429 =
            "{\"errors\":[{\"code\":\"QuotaExceeded\","
                    + "\"message\":\"You exceeded your quota for the requested resource.\","
                    + "\"details\":\"\"}]}";

    public static final String ERROR_500 =
            "{\"errors\":[{\"code\":\"InternalFailure\","
                    + "\"message\":\"We encountered an internal error. Please try again.\","
                    + "\"details\":\"\"}]}";

    private static final String JSON = "application/json";
    private static final String REQUEST_ID = "x-amzn-RequestId";
    private static final String STUB_REQUEST_ID = "11111111-2222-3333-4444-555555555555";

    /** The credential header SP-API actually authenticates with. */
    private static final String TOKEN_HEADER = "x-amz-access-token";

    /** LWA's real token path, reused by the stub so the client code is unchanged. */
    public static final String LWA_TOKEN_PATH = "/auth/o2/token";

    private SpApiStubs() {
    }

    // ---- Happy paths ------------------------------------------------------

    /** Serves a successful orders page, with the advertised rate limit header. */
    public static void ordersSucceed(WireMockServer server, String path) {
        server.stubFor(get(urlPathEqualTo(path))
                .willReturn(ok(Fixtures.load("orders-final-page.json")).withHeader("x-amzn-RateLimit-Limit", "0.0055")));
    }

    /** Serves a catalog item lookup for any ASIN path. */
    public static void catalogItemSucceeds(WireMockServer server) {
        server.stubFor(get(urlPathMatching("/catalog/2022-04-01/items/[A-Z0-9]+"))
                .willReturn(ok(Fixtures.load("catalog-item.json")).withHeader("x-amzn-RateLimit-Limit", "2.0")));
    }

    public static void inventorySucceeds(WireMockServer server, String path) {
        server.stubFor(get(urlPathEqualTo(path))
                .willReturn(ok(Fixtures.load("inventory-summaries.json")).withHeader("x-amzn-RateLimit-Limit", "2.0")));
    }

    /** Serves a single merchant-fulfilled, still-unshipped order for any order id. */
    public static void singleOrderSucceeds(WireMockServer server) {
        server.stubFor(get(urlPathMatching("/orders/v0/orders/[A-Za-z0-9_-]+"))
                .willReturn(ok(Fixtures.load("order-mfn-unshipped.json"))));
    }

    /**
     * Routes an order lookup by id, so one stub serves both fulfilment states.
     *
     * <p>The two states are the point. A suite that only ever reads an MFN order proves
     * the parser handles one shape; the divergence — Amazon-fulfilled and already
     * shipped, with no EasyShip status at all — is where a client that assumed every
     * order carries every field actually breaks.
     *
     * <p>Priorities are explicit because the id patterns overlap, and last-stub-wins is
     * not a contract worth relying on. The ids themselves are resolved from
     * {@link SandboxCase} rather than written here, so the stub cannot drift out of
     * agreement with what the client actually sends — a mismatch that would surface as a
     * 404 from the stub and read like a bug in the code under test.
     */
    public static void orderDetailByTestCase(WireMockServer server) {
        String orderPath = "/orders/v0/orders/";

        server.stubFor(get(urlPathEqualTo(orderPath + SandboxCase.ORDER_INVALID.value()))
                .atPriority(1)
                .willReturn(errorResponse(400, ERROR_400)));

        server.stubFor(get(urlPathEqualTo(orderPath + SandboxCase.ORDER_AFN_SHIPPED.value()))
                .atPriority(2)
                .willReturn(ok(Fixtures.load("order-afn-shipped.json"))));

        server.stubFor(get(urlPathEqualTo(orderPath + SandboxCase.ORDER_MFN_UNSHIPPED.value()))
                .atPriority(3)
                .willReturn(ok(Fixtures.load("order-mfn-unshipped.json"))));

        server.stubFor(get(urlPathMatching("/orders/v0/orders/[A-Za-z0-9_-]+"))
                .atPriority(10)
                .willReturn(errorResponse(404, ERROR_404)));
    }

    /**
     * Catalog keyword search, enforcing the {@code marketplaceIds} the API requires.
     *
     * <p>Encoding the rejection in the stub rather than only asserting the sandbox's
     * documented 400 means the client's own parameter handling is under test: a client
     * that quietly defaults a missing marketplace would pass against a stub that always
     * returns results, and fail in production.
     */
    public static void catalogSearchSucceeds(WireMockServer server, String path) {
        server.stubFor(get(urlPathEqualTo(path))
                .atPriority(1)
                .withQueryParam("marketplaceIds", absent())
                .willReturn(errorResponse(400, ERROR_400)));

        server.stubFor(get(urlPathEqualTo(path))
                .atPriority(2)
                .withQueryParam("marketplaceIds", matching(".+"))
                .willReturn(ok(Fixtures.load("catalog-search.json"))
                        .withHeader("x-amzn-RateLimit-Limit", "2.0")));
    }

    /** An ASIN that is well formed but that Amazon does not hold. */
    public static void catalogItemNotFound(WireMockServer server) {
        server.stubFor(get(urlPathMatching("/catalog/2022-04-01/items/[A-Z0-9]+"))
                .willReturn(errorResponse(404, ERROR_404)));
    }

    public static void marketplacesSucceed(WireMockServer server, String path) {
        server.stubFor(get(urlPathEqualTo(path))
                .willReturn(ok(Fixtures.load("marketplace-participations.json"))));
    }

    // ---- Credential enforcement (steps 11 and 12) --------------------------

    /**
     * Behaves like SP-API does about credentials: a request carrying a non-empty
     * {@code x-amz-access-token} gets its data, a request without one gets 401.
     *
     * <p>This is what makes the logout assertions meaningful. Checking that the
     * context field is null only proves the test helper works; making the endpoint
     * reject the call proves the client genuinely stopped sending the credential.
     */
    public static void requireAccessToken(WireMockServer server, String path) {
        server.stubFor(get(urlPathEqualTo(path))
                .withHeader(TOKEN_HEADER, matching(".+"))
                .willReturn(ok(Fixtures.load("orders-final-page.json"))));

        server.stubFor(get(urlPathEqualTo(path))
                .withHeader(TOKEN_HEADER, absent())
                .willReturn(aResponse()
                        .withStatus(401)
                        .withHeader("Content-Type", JSON)
                        .withHeader(REQUEST_ID, STUB_REQUEST_ID)
                        .withBody(ERROR_401)));
    }

    // ---- LWA token endpoint -----------------------------------------------

    /**
     * A stubbed LWA token endpoint. Used by the hermetic auth scenarios, so that
     * token handling can be tested on a machine with no Amazon credentials at all.
     *
     * <p>The token value is obviously fake by design — nothing here should ever be
     * mistaken for a real credential if it does end up in a log.
     */
    public static void lwaTokenSucceeds(WireMockServer server, int expiresInSeconds) {
        server.stubFor(post(urlPathEqualTo(LWA_TOKEN_PATH))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", JSON)
                        .withBody("{\"access_token\":\"Atza|STUB-NOT-A-REAL-TOKEN\","
                                + "\"token_type\":\"bearer\","
                                + "\"expires_in\":" + expiresInSeconds + ","
                                + "\"refresh_token\":\"Atzr|STUB-NOT-A-REAL-TOKEN\"}")));
    }

    /** LWA refusing a grant, in the RFC 6749 §5.2 error shape. */
    public static void lwaTokenFails(WireMockServer server, int status, String errorCode) {
        server.stubFor(post(urlPathEqualTo(LWA_TOKEN_PATH))
                .willReturn(aResponse()
                        .withStatus(status)
                        .withHeader("Content-Type", JSON)
                        .withBody("{\"error\":\"" + errorCode + "\","
                                + "\"error_description\":\"Stubbed LWA rejection for test purposes.\"}")));
    }

    /**
     * Issues a different access token on every call, so a re-authentication test can
     * prove it received a genuinely new credential rather than a cached one.
     *
     * <p>Scenario state rather than a random value on purpose: the assertion is
     * "token 2 differs from token 1", and that must hold deterministically on every
     * run instead of relying on a generator not repeating itself.
     */
    public static void lwaTokenRotates(WireMockServer server, int expiresInSeconds) {
        String scenario = "lwa-token-rotation";
        String state = Scenario.STARTED;

        for (int i = 1; i <= 2; i++) {
            String nextState = "rotated-" + i;
            server.stubFor(post(urlPathEqualTo(LWA_TOKEN_PATH))
                    .inScenario(scenario)
                    .whenScenarioStateIs(state)
                    .willReturn(aResponse()
                            .withStatus(200)
                            .withHeader("Content-Type", JSON)
                            .withBody("{\"access_token\":\"Atza|STUB-NOT-A-REAL-TOKEN-" + i + "\","
                                    + "\"token_type\":\"bearer\","
                                    + "\"expires_in\":" + expiresInSeconds + "}"))
                    .willSetStateTo(nextState));
            state = nextState;
        }
    }

    /**
     * A 200 whose body parses but carries no {@code access_token}.
     *
     * <p>Worth stubbing explicitly because it is the failure a lenient client handles
     * worst: the response looks successful, so a client that does not check the field
     * caches a null credential and fails much later, somewhere unrelated.
     */
    public static void lwaTokenSucceedsWithoutToken(WireMockServer server) {
        server.stubFor(post(urlPathEqualTo(LWA_TOKEN_PATH))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", JSON)
                        .withBody("{\"token_type\":\"bearer\",\"expires_in\":3600}")));
    }

    /**
     * The token endpoint being down. Deliberately not an OAuth error body — an
     * outage is an infrastructure failure, and a client that only knows how to parse
     * {@code {"error":...}} must still fail loudly here rather than yield a null token.
     */
    public static void lwaUnavailable(WireMockServer server) {
        server.stubFor(post(urlPathEqualTo(LWA_TOKEN_PATH))
                .willReturn(aResponse()
                        .withStatus(503)
                        .withHeader("Content-Type", "text/html")
                        .withBody("<html><body>503 Service Unavailable</body></html>")));
    }

    // ---- Throttling and transient failure ---------------------------------

    /**
     * Returns 429 with a {@code Retry-After} header for the first
     * {@code throttledResponses} calls, then 200.
     *
     * <p>This is the shape that matters for step 7: the client must read
     * {@code Retry-After} and wait that long, rather than applying its own backoff
     * curve and hammering the endpoint early.
     */
    public static void throttleThenSucceed(WireMockServer server, String path,
                                           int throttledResponses, int retryAfterSeconds) {
        String scenario = "throttle-then-succeed";
        String state = Scenario.STARTED;

        for (int i = 1; i <= throttledResponses; i++) {
            String nextState = "throttled-" + i;
            server.stubFor(get(urlPathEqualTo(path))
                    .inScenario(scenario)
                    .whenScenarioStateIs(state)
                    .willReturn(aResponse()
                            .withStatus(429)
                            .withHeader("Content-Type", JSON)
                            .withHeader("Retry-After", String.valueOf(retryAfterSeconds))
                            .withHeader("x-amzn-RateLimit-Limit", "0.0055")
                            .withHeader(REQUEST_ID, STUB_REQUEST_ID)
                            .withBody(ERROR_429))
                    .willSetStateTo(nextState));
            state = nextState;
        }

        server.stubFor(get(urlPathEqualTo(path))
                .inScenario(scenario)
                .whenScenarioStateIs(state)
                .willReturn(ok(Fixtures.load("orders-final-page.json"))));
    }

    /**
     * Fails with {@code status} for the first {@code failures} calls, then succeeds.
     * Used for step 8: transient 500s recovered by exponential backoff.
     */
    public static void failThenSucceed(WireMockServer server, String path, int failures, int status) {
        String scenario = "fail-then-succeed";
        String state = Scenario.STARTED;
        String body = status >= 500 ? ERROR_500 : ERROR_400;

        for (int i = 1; i <= failures; i++) {
            String nextState = "failed-" + i;
            server.stubFor(get(urlPathEqualTo(path))
                    .inScenario(scenario)
                    .whenScenarioStateIs(state)
                    .willReturn(aResponse()
                            .withStatus(status)
                            .withHeader("Content-Type", JSON)
                            .withHeader(REQUEST_ID, STUB_REQUEST_ID)
                            .withBody(body))
                    .willSetStateTo(nextState));
            state = nextState;
        }

        server.stubFor(get(urlPathEqualTo(path))
                .inScenario(scenario)
                .whenScenarioStateIs(state)
                .willReturn(ok(Fixtures.load("orders-final-page.json"))));
    }

    /** Never recovers. Used for step 9: stopping safely once attempts run out. */
    public static void alwaysFail(WireMockServer server, String path, int status) {
        String body = switch (status) {
            case 401 -> ERROR_401;
            case 403 -> ERROR_403;
            case 404 -> ERROR_404;
            case 429 -> ERROR_429;
            case 400 -> ERROR_400;
            default -> ERROR_500;
        };
        server.stubFor(get(urlPathEqualTo(path))
                .willReturn(aResponse()
                        .withStatus(status)
                        .withHeader("Content-Type", JSON)
                        .withHeader(REQUEST_ID, STUB_REQUEST_ID)
                        .withBody(body)));
    }

    /** Any path under the SP-API surface fails with {@code status}. */
    public static void alwaysFailAnyPath(WireMockServer server, int status) {
        alwaysFailMatching(server, "/.*", status);
    }

    public static void alwaysFailMatching(WireMockServer server, String pathRegex, int status) {
        String body = switch (status) {
            case 401 -> ERROR_401;
            case 403 -> ERROR_403;
            case 404 -> ERROR_404;
            default -> ERROR_500;
        };
        server.stubFor(get(urlPathMatching(pathRegex))
                .willReturn(aResponse()
                        .withStatus(status)
                        .withHeader("Content-Type", JSON)
                        .withHeader(REQUEST_ID, STUB_REQUEST_ID)
                        .withBody(body)));
    }

    /**
     * Holds the response back past the client's read timeout, so the client must
     * surface a timeout rather than hang forever.
     */
    public static void respondAfterDelay(WireMockServer server, String path, int delayMs) {
        server.stubFor(get(urlPathEqualTo(path))
                .willReturn(ok(Fixtures.load("orders-final-page.json")).withFixedDelay(delayMs)));
    }

    // ---- Pagination -------------------------------------------------------

    /**
     * Two-page sequence: the first call returns a {@code NextToken}, and only a call
     * carrying that token gets the final page. Sending no token, or the wrong one,
     * returns 400 — which is what catches the common bug of dropping the original
     * query parameters on the follow-up request.
     */
    public static void paginatedOrders(WireMockServer server, String path, String nextToken) {
        server.stubFor(get(urlPathEqualTo(path))
                .withQueryParam("NextToken", equalTo(nextToken))
                .willReturn(ok(Fixtures.load("orders-final-page.json"))));

        server.stubFor(get(urlPathEqualTo(path))
                .withQueryParam("NextToken", absent())
                .willReturn(ok(Fixtures.load("orders-first-page.json"))));
    }

    /**
     * Two-page sequence that also enforces Amazon's parameter-resend rule.
     *
     * <p>The sandbox cannot be asked to reject a dropped {@code MarketplaceIds}, so this
     * stub encodes the documented rule instead: {@code NextToken} must be accompanied by
     * the original filter parameters, and a token nobody issued is refused.
     *
     * <p>Priorities are set explicitly rather than relying on WireMock's
     * last-stub-wins default. Four overlapping matchers with implicit precedence is a
     * stub that works until someone reorders the registrations, and then fails in a way
     * that looks like a client bug.
     *
     * <table>
     *   <caption>Match order</caption>
     *   <tr><th>Priority</th><th>Request</th><th>Response</th></tr>
     *   <tr><td>1</td><td>no MarketplaceIds</td><td>400 InvalidInput</td></tr>
     *   <tr><td>2</td><td>the issued NextToken, params resent</td><td>final page</td></tr>
     *   <tr><td>3</td><td>any other NextToken</td><td>400 InvalidInput</td></tr>
     *   <tr><td>4</td><td>no NextToken</td><td>first page</td></tr>
     * </table>
     */
    public static void paginatedOrdersEnforcingResend(WireMockServer server, String path,
                                                      String nextToken, String marketplaceId) {
        server.stubFor(get(urlPathEqualTo(path))
                .atPriority(1)
                .withQueryParam("MarketplaceIds", absent())
                .willReturn(errorResponse(400, ERROR_400)));

        server.stubFor(get(urlPathEqualTo(path))
                .atPriority(2)
                .withQueryParam("MarketplaceIds", equalTo(marketplaceId))
                .withQueryParam("NextToken", equalTo(nextToken))
                .willReturn(ok(Fixtures.load("orders-final-page.json"))));

        server.stubFor(get(urlPathEqualTo(path))
                .atPriority(3)
                .withQueryParam("NextToken", matching(".+"))
                .willReturn(errorResponse(400, ERROR_400)));

        server.stubFor(get(urlPathEqualTo(path))
                .atPriority(4)
                .withQueryParam("MarketplaceIds", equalTo(marketplaceId))
                .withQueryParam("NextToken", absent())
                .willReturn(ok(Fixtures.load("orders-first-page.json"))));
    }

    /**
     * A well-formed page holding no orders.
     *
     * <p>An empty result is a normal answer — a seller with no orders in the window —
     * and must not be mistaken for a failure. Clients that treat "no rows" as an error
     * are a recurring source of false alarms, so the case is asserted rather than
     * assumed.
     */
    public static void ordersEmpty(WireMockServer server, String path) {
        server.stubFor(get(urlPathEqualTo(path))
                .willReturn(ok(Fixtures.load("orders-empty-page.json"))));
    }

    private static ResponseDefinitionBuilder errorResponse(int status, String body) {
        return aResponse()
                .withStatus(status)
                .withHeader("Content-Type", JSON)
                .withHeader(REQUEST_ID, STUB_REQUEST_ID)
                .withBody(body);
    }

    private static ResponseDefinitionBuilder ok(String body) {
        return aResponse()
                .withStatus(200)
                .withHeader("Content-Type", JSON)
                .withHeader(REQUEST_ID, STUB_REQUEST_ID)
                .withBody(body);
    }
}
