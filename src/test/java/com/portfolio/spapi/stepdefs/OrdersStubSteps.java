package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.clients.OrdersClient;
import com.portfolio.spapi.context.TestContext;
import com.portfolio.spapi.support.Fixtures;
import com.portfolio.spapi.support.Json;
import com.portfolio.spapi.wiremock.SpApiStubs;
import com.portfolio.spapi.wiremock.WireMockLifecycle;
import io.cucumber.java.en.Given;

/**
 * Steps that stand a fake Orders endpoint up in front of the client.
 *
 * <p>These cover the pagination behaviour the static sandbox cannot be made to
 * demonstrate. The sandbox will hand back a {@code NextToken} for its documented magic
 * value, but it will not reject a follow-up request that dropped
 * {@code MarketplaceIds}, and it holds no seller with an empty order history. Both are
 * real contract behaviour, so they are stubbed rather than left untested.
 *
 * <p>The token the stub issues is taken from the committed fixture instead of being
 * invented here. If the fixture's {@code NextToken} is ever edited, the stub follows it
 * automatically rather than silently ceasing to match.
 */
public class OrdersStubSteps {

    /**
     * The {@code NextToken} carried by {@code fixtures/orders-first-page.json}.
     *
     * <p>Read from the fixture rather than restated here. A copy would be one edit away
     * from disagreeing with the file, and the failure that produced would be a stub
     * quietly refusing to match — reported as a 400 from the client, which looks like a
     * bug in the code under test rather than in the test setup.
     */
    static String fixtureNextToken() {
        String token = Json.parse(Fixtures.load("orders-first-page.json"))
                .path("payload").path("NextToken").asText(null);

        if (token == null || token.isBlank()) {
            throw new IllegalStateException(
                    "fixtures/orders-first-page.json has no payload.NextToken. It is the "
                            + "first page of a two-page set, so it must advertise one.");
        }
        return token;
    }

    private final TestContext context;
    private final WireMockLifecycle wireMock;

    public OrdersStubSteps(TestContext context, WireMockLifecycle wireMock) {
        this.context = context;
        this.wireMock = wireMock;
    }

    @Given("the orders endpoint is stubbed to return two pages")
    public void theOrdersEndpointIsStubbedToPaginate() {
        SpApiStubs.paginatedOrdersEnforcingResend(
                wireMock.server(),
                OrdersClient.ORDERS_PATH,
                fixtureNextToken(),
                context.config().marketplaceId());
    }

    @Given("the orders endpoint is stubbed to return an empty page of orders")
    public void theOrdersEndpointIsStubbedEmpty() {
        SpApiStubs.ordersEmpty(wireMock.server(), OrdersClient.ORDERS_PATH);
    }

    @Given("the orders endpoint is stubbed to require an access token")
    public void theOrdersEndpointIsStubbedToRequireAToken() {
        SpApiStubs.requireAccessToken(wireMock.server(), OrdersClient.ORDERS_PATH);
    }
}
