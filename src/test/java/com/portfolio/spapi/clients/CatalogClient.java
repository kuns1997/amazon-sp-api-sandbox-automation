package com.portfolio.spapi.clients;

import com.portfolio.spapi.context.TestContext;
import io.restassured.response.Response;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Catalog Items API v2022-04-01 — step 3 of the seller flow.
 *
 * <p>Two operations, with different sandbox characteristics worth knowing:
 *
 * <ul>
 *   <li>{@link #searchByKeywords} has a documented <em>static</em> sandbox case.
 *       The magic values below are matched literally by the sandbox, so they are
 *       load-bearing: change {@code keywords} and the sandbox stops matching and
 *       returns a 400 rather than the seeded result.</li>
 *   <li>{@link #getItemByAsin} has no confirmed static case, so its hard
 *       assertions live in a WireMock-backed scenario. The sandbox scenario for it
 *       asserts contract shape rather than a specific ASIN.</li>
 * </ul>
 */
public class CatalogClient extends SpApiClient {

    public static final String SEARCH_PATH = "/catalog/2022-04-01/items";
    public static final String ITEM_PATH = "/catalog/2022-04-01/items/{asin}";

    /** Keyword set the static sandbox matches on. Must be exactly this. */
    public static final String SANDBOX_KEYWORDS = "samsung,tv";

    /** ASIN the static sandbox returns for {@link #SANDBOX_KEYWORDS}. */
    public static final String SANDBOX_ASIN = "B07N4M94X4";

    /**
     * The full includedData set the documented sandbox case sends. Requesting a
     * subset changes the request signature the static sandbox matches against.
     */
    public static final List<String> SANDBOX_INCLUDED_DATA = List.of(
            "attributes", "dimensions", "identifiers", "images", "productTypes",
            "relationships", "salesRanks", "summaries", "vendorDetails");

    public CatalogClient(TestContext context) {
        super(context);
    }

    /** The documented static-sandbox search. Returns one seeded item. */
    public Response searchSandboxKeywords() {
        return searchByKeywords(SANDBOX_KEYWORDS, config.marketplaceId(), SANDBOX_INCLUDED_DATA);
    }

    public Response searchByKeywords(String keywords, String marketplaceIds, List<String> includedData) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("keywords", keywords);
        params.put("marketplaceIds", marketplaceIds);
        if (includedData != null && !includedData.isEmpty()) {
            params.put("includedData", String.join(",", includedData));
        }
        return get(SEARCH_PATH, params);
    }

    /** Look up a single item by ASIN. */
    public Response getItemByAsin(String asin) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("marketplaceIds", config.marketplaceId());
        params.put("includedData", String.join(",", SANDBOX_INCLUDED_DATA));
        return get(ITEM_PATH.replace("{asin}", asin), params);
    }

    /** Deliberately omits {@code marketplaceIds}, which the API requires. */
    public Response searchWithoutMarketplace(String keywords) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("keywords", keywords);
        return get(SEARCH_PATH, params);
    }
}
