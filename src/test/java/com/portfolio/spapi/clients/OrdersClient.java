package com.portfolio.spapi.clients;

import com.portfolio.spapi.context.TestContext;
import io.restassured.response.Response;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Orders API v0 — steps 5 and 6 of the seller flow.
 *
 * <p>The static sandbox matches on exact magic values in {@code CreatedAfter} and in
 * the order id, rather than on real data. Those values are not example dates and must
 * be sent literally — but they are not written here either. They live in
 * {@link com.portfolio.spapi.config.SandboxCase}, which resolves each one through
 * configuration, so a scenario can name the case it means and one place owns what that
 * resolves to.
 *
 * <p>Fulfilment-status coverage (step 6) rides on two of those cases: one MFN order
 * still unshipped and one AFN order already shipped give two genuinely different
 * fulfilment states without needing a second API.
 */
public class OrdersClient extends SpApiClient {

    public static final String ORDERS_PATH = "/orders/v0/orders";
    public static final String ORDER_PATH = "/orders/v0/orders/{orderId}";

    public OrdersClient(TestContext context) {
        super(context);
    }

    // ---- Listing and pagination -------------------------------------------

    /** First page for a given static-sandbox case. */
    public Response getOrders(String createdAfter) {
        return get(ORDERS_PATH, ordersParams(createdAfter, null));
    }

    /**
     * Next page. Amazon requires the original query parameters to be resent
     * alongside {@code NextToken} — dropping them is the classic pagination bug,
     * and it surfaces as a 400 rather than as a wrong page.
     */
    public Response getOrdersPage(String createdAfter, String nextToken) {
        return get(ORDERS_PATH, ordersParams(createdAfter, nextToken));
    }

    /** Deliberately omits the required {@code MarketplaceIds}. */
    public Response getOrdersWithoutMarketplace(String createdAfter) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("CreatedAfter", createdAfter);
        return get(ORDERS_PATH, params);
    }

    /** Sends a NextToken the service never issued. */
    public Response getOrdersWithBadNextToken(String createdAfter, String bogusToken) {
        return get(ORDERS_PATH, ordersParams(createdAfter, bogusToken));
    }

    /**
     * Sends {@code NextToken} alone, dropping the original filter parameters.
     *
     * <p>This reproduces the most common pagination defect against SP-API. It is easy to
     * write because it feels right — the token is opaque and appears to carry the query
     * with it — and Amazon rejects it with a 400. Worth an explicit test because the
     * symptom is a hard failure on page 2 of a result set, so a suite that only ever
     * reads one page will never see it.
     */
    public Response getNextPageDroppingOriginalParams(String nextToken) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("NextToken", nextToken);
        return get(ORDERS_PATH, params);
    }

    // ---- Single order / fulfilment status ---------------------------------

    public Response getOrder(String orderId) {
        return get(ORDER_PATH.replace("{orderId}", orderId), Map.of());
    }

    /** Path used by the retry executor, which manages its own recording. */
    public Response getOrdersNoRecord(String createdAfter) {
        return getWithoutRecording(ORDERS_PATH, ordersParams(createdAfter, null));
    }

    public String ordersPath() {
        return ORDERS_PATH;
    }

    private Map<String, Object> ordersParams(String createdAfter, String nextToken) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("MarketplaceIds", config.marketplaceId());
        params.put("CreatedAfter", createdAfter);
        if (nextToken != null && !nextToken.isBlank()) {
            params.put("NextToken", nextToken);
        }
        return params;
    }
}
