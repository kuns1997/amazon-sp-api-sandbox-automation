package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.clients.CatalogClient;
import com.portfolio.spapi.clients.InventoryClient;
import com.portfolio.spapi.clients.OrdersClient;
import com.portfolio.spapi.wiremock.SpApiStubs;
import com.portfolio.spapi.wiremock.WireMockLifecycle;
import io.cucumber.java.en.Given;

/**
 * Stub setup for the SP-API endpoints that are not Orders pagination.
 *
 * <p>Kept in one class rather than one per endpoint because these are all the same
 * shape — stand a stub up, register nothing else — and five classes holding two
 * methods each would be structure for its own sake. {@link OrdersStubSteps} stays
 * separate because pagination stubs carry real logic about token and parameter
 * matching, which is worth reading on its own.
 *
 * <p>Nothing here reaches Amazon. The {@code @wiremock} hook has already started the
 * server and repointed the scenario's base URL at it before any of these run.
 */
public class SpApiStubSteps {

    private final WireMockLifecycle wireMock;

    public SpApiStubSteps(WireMockLifecycle wireMock) {
        this.wireMock = wireMock;
    }

    // ---- Catalog ----------------------------------------------------------

    @Given("the catalog search endpoint is stubbed to return one item")
    public void theCatalogSearchEndpointIsStubbed() {
        SpApiStubs.catalogSearchSucceeds(wireMock.server(), CatalogClient.SEARCH_PATH);
    }

    @Given("the catalog item endpoint is stubbed to return an item")
    public void theCatalogItemEndpointIsStubbed() {
        SpApiStubs.catalogItemSucceeds(wireMock.server());
    }

    @Given("the catalog item endpoint is stubbed to hold no such ASIN")
    public void theCatalogItemEndpointIsStubbedNotFound() {
        SpApiStubs.catalogItemNotFound(wireMock.server());
    }

    // ---- Inventory --------------------------------------------------------

    @Given("the inventory endpoint is stubbed to return one summary")
    public void theInventoryEndpointIsStubbed() {
        SpApiStubs.inventorySucceeds(wireMock.server(), InventoryClient.SUMMARIES_PATH);
    }

    // ---- Order detail -----------------------------------------------------

    @Given("the order detail endpoint is stubbed with both fulfilment states")
    public void theOrderDetailEndpointIsStubbed() {
        SpApiStubs.orderDetailByTestCase(wireMock.server());
    }

    // ---- Throttling and transient failure ---------------------------------

    @Given("the orders endpoint is stubbed to throttle {int} time(s) then succeed, asking for {int} seconds")
    public void theOrdersEndpointIsStubbedToThrottle(int throttles, int retryAfterSeconds) {
        SpApiStubs.throttleThenSucceed(
                wireMock.server(), OrdersClient.ORDERS_PATH, throttles, retryAfterSeconds);
    }

    @Given("the orders endpoint is stubbed to fail {int} time(s) with status {int} then succeed")
    public void theOrdersEndpointIsStubbedToFailThenSucceed(int failures, int status) {
        SpApiStubs.failThenSucceed(
                wireMock.server(), OrdersClient.ORDERS_PATH, failures, status);
    }

    @Given("the orders endpoint is stubbed to always fail with status {int}")
    public void theOrdersEndpointIsStubbedToAlwaysFail(int status) {
        SpApiStubs.alwaysFail(wireMock.server(), OrdersClient.ORDERS_PATH, status);
    }

    @Given("the orders endpoint is stubbed to succeed with a rate limit header")
    public void theOrdersEndpointIsStubbedWithRateLimitHeader() {
        SpApiStubs.ordersSucceed(wireMock.server(), OrdersClient.ORDERS_PATH);
    }
}
