package com.portfolio.spapi.clients;

import com.portfolio.spapi.context.TestContext;
import io.restassured.response.Response;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * FBA Inventory API v1 — step 4 of the seller flow.
 *
 * <p>Important sandbox caveat: FBA Inventory is a <em>dynamic</em> sandbox
 * ({@code "x-amzn-api-sandbox": {"dynamic": {}}}), not a static one. There is no
 * seeded data behind it, so {@code inventorySummaries} can legitimately come back
 * as an empty array.
 *
 * <p>That shapes the tests: sandbox scenarios assert the response <em>contract</em>
 * — status, schema, pagination envelope, granularity echo — and never a specific
 * quantity. Quantity assertions belong to the WireMock-backed scenarios, where the
 * data is deterministic. Asserting {@code fulfillableQuantity == 5} against a
 * dynamic sandbox produces a test that passes today and fails next week for no
 * reason anyone can find.
 */
public class InventoryClient extends SpApiClient {

    public static final String SUMMARIES_PATH = "/fba/inventory/v1/summaries";

    public InventoryClient(TestContext context) {
        super(context);
    }

    /** Inventory across the marketplace, with summaries included. */
    public Response getSummaries() {
        return get(SUMMARIES_PATH, baseParams(true));
    }

    /** Inventory narrowed to a single seller SKU. */
    public Response getSummariesForSku(String sellerSku) {
        Map<String, Object> params = baseParams(true);
        params.put("sellerSkus", sellerSku);
        return get(SUMMARIES_PATH, params);
    }

    /** Deliberately omits the required {@code granularityType}. */
    public Response getSummariesWithoutGranularity() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("marketplaceIds", config.marketplaceId());
        params.put("details", "true");
        return get(SUMMARIES_PATH, params);
    }

    private Map<String, Object> baseParams(boolean details) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("details", String.valueOf(details));
        params.put("granularityType", "Marketplace");
        params.put("granularityId", config.marketplaceId());
        params.put("marketplaceIds", config.marketplaceId());
        params.put("startDateTime",
                Instant.now().minus(30, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString());
        return params;
    }
}
