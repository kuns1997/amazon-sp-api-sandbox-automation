package com.portfolio.spapi.clients;

import com.portfolio.spapi.context.TestContext;
import io.restassured.response.Response;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Orders API v0 — steps 5 and 6 of the seller flow.
 *
 * <p>The static sandbox matches on exact magic values in {@code CreatedAfter} and in
 * the order id, rather than on real data. The constants below are those values;
 * they are not example dates and must be sent literally.
 *
 * <table>
 *   <caption>Documented static sandbox cases</caption>
 *   <tr><th>Value</th><th>Behaviour</th></tr>
 *   <tr><td>{@link #TEST_CASE_200}</td><td>two orders, no NextToken</td></tr>
 *   <tr><td>{@link #TEST_CASE_200_NEXT_TOKEN}</td><td>first page plus a NextToken</td></tr>
 *   <tr><td>{@link #TEST_CASE_400}</td><td>400 InvalidInput</td></tr>
 *   <tr><td>{@link #ORDER_MFN_UNSHIPPED}</td><td>Unshipped / MFN order</td></tr>
 *   <tr><td>{@link #ORDER_AFN_SHIPPED}</td><td>Shipped / AFN order</td></tr>
 * </table>
 *
 * <p>Fulfilment-status coverage (step 6) rides on these last two: one MFN order
 * still unshipped and one AFN order already shipped give two genuinely different
 * fulfilment states without needing a second API.
 */
public class OrdersClient extends SpApiClient {

    public static final String ORDERS_PATH = "/orders/v0/orders";
    public static final String ORDER_PATH = "/orders/v0/orders/{orderId}";

    /** Static sandbox: returns a page of orders with no NextToken. */
    public static final String TEST_CASE_200 = "TEST_CASE_200";

    /** Static sandbox: returns a first page plus a NextToken for the second. */
    public static final String TEST_CASE_200_NEXT_TOKEN = "TEST_CASE_200_NEXT_TOKEN";

    /** Static sandbox: returns 400 InvalidInput. */
    public static final String TEST_CASE_400 = "TEST_CASE_400";

    /** Order id case yielding an Unshipped, merchant-fulfilled (MFN) order. */
    public static final String ORDER_MFN_UNSHIPPED = "TEST_CASE_200";

    /** Order id case yielding a Shipped, Amazon-fulfilled (AFN) order. */
    public static final String ORDER_AFN_SHIPPED = "TEST_CASE_IBA_200";

    /** Order id case yielding 400 InvalidInput. */
    public static final String ORDER_INVALID = "TEST_CASE_400";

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
