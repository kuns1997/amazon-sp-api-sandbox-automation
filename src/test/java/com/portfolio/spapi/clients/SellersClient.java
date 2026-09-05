package com.portfolio.spapi.clients;

import com.portfolio.spapi.context.TestContext;
import io.restassured.response.Response;

import java.util.Map;

/**
 * Sellers API v1 — step 2 of the seller flow: prove the credential actually opens
 * a marketplace before blaming a later 403 on the catalog or orders endpoint.
 *
 * <p>{@code getMarketplaceParticipations} is the cheapest useful connectivity check
 * SP-API offers: it needs no parameters, and its response tells you which
 * marketplaces this token is authorised for.
 */
public class SellersClient extends SpApiClient {

    public static final String MARKETPLACE_PARTICIPATIONS = "/sellers/v1/marketplaceParticipations";

    public SellersClient(TestContext context) {
        super(context);
    }

    public Response getMarketplaceParticipations() {
        return get(MARKETPLACE_PARTICIPATIONS, Map.of());
    }
}
