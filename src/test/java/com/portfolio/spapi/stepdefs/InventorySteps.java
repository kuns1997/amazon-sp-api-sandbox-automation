package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.clients.InventoryClient;
import com.portfolio.spapi.context.TestContext;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;

import java.util.List;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;

/**
 * FBA Inventory v1 steps.
 *
 * <p>The split in these assertions is deliberate and is the whole reason this file
 * reads differently from {@link OrdersSteps}. FBA Inventory is a <em>dynamic</em>
 * sandbox with no seeded data, so {@code inventorySummaries} can legitimately come
 * back empty. Asserting {@code fulfillableQuantity == 12} against it would produce a
 * test that passes today and fails next week with no defect behind it — the worst
 * kind of red, because it trains people to ignore the suite.
 *
 * <p>So: the {@code @sandbox} scenarios assert the response <em>contract</em> — status,
 * schema, granularity echo, and the internal arithmetic of any summary that does come
 * back. The {@code @wiremock} scenarios assert specific quantities, because there the
 * data is fixed.
 */
public class InventorySteps {

    private final TestContext context;
    private final InventoryClient inventory;

    public InventorySteps(TestContext context) {
        this.context = context;
        this.inventory = new InventoryClient(context);
    }

    // ---- When -------------------------------------------------------------

    @When("the seller requests their FBA inventory summaries")
    public void theSellerRequestsInventorySummaries() {
        inventory.getSummaries();
    }

    @When("the seller requests FBA inventory for the configured seller SKU")
    public void theSellerRequestsInventoryForTheConfiguredSku() {
        inventory.getSummariesForSku(context.config().testSku());
    }

    @When("the seller requests FBA inventory without a granularity type")
    public void theSellerRequestsInventoryWithoutGranularity() {
        inventory.getSummariesWithoutGranularity();
    }

    // ---- Then: contract ---------------------------------------------------

    @Then("the inventory response carries a summaries array")
    public void theInventoryResponseCarriesASummariesArray() {
        List<Object> summaries = summaries();

        assertThat("No 'payload.inventorySummaries' array. An account with no FBA stock "
                        + "must still return an empty array rather than omitting the node, "
                        + "or every consumer has to special-case null.",
                summaries, notNullValue());
    }

    /**
     * The granularity the response echoes must be the one that was asked for.
     *
     * <p>A service that silently widened the granularity would return numbers that look
     * plausible and describe a different scope than the caller requested — the kind of
     * defect that reaches a stock report as an over-count nobody can explain.
     */
    @Then("the inventory response echoes the requested marketplace granularity")
    public void theInventoryResponseEchoesGranularity() {
        Response response = context.lastResponse();
        String type = response.jsonPath().getString("payload.granularity.granularityType");
        String id = response.jsonPath().getString("payload.granularity.granularityId");

        assertThat("No granularity echoed on the inventory response", type, notNullValue());
        assertThat("Inventory was aggregated at a different granularity than requested",
                type, equalTo("Marketplace"));
        assertThat("Inventory came back scoped to a different marketplace than requested",
                id, equalTo(context.config().marketplaceId()));
    }

    @Then("the inventory response contains exactly {int} summary/summaries")
    public void theInventoryResponseContainsExactly(int expected) {
        assertThat("Wrong number of inventory summaries", summaries(), hasSize(expected));
    }

    @Then("every inventory summary identifies a seller SKU")
    public void everyInventorySummaryIdentifiesASellerSku() {
        List<String> skus = context.lastResponse().jsonPath()
                .getList("payload.inventorySummaries.sellerSku");

        assertThat("No seller SKUs on the inventory response", skus, notNullValue());
        skus.forEach(sku -> assertThat(
                "An inventory summary came back with no seller SKU, so it cannot be "
                        + "reconciled against the seller's own catalogue",
                sku != null && !sku.isBlank(), is(true)));
    }

    /**
     * Quantities have to add up.
     *
     * <p>{@code totalQuantity} is reported alongside the breakdown rather than derived
     * from it, so the two can disagree. When they do, whichever number a downstream
     * report happens to read decides whether stock looks available — and the mismatch is
     * invisible unless something checks. This is the assertion that a schema cannot make.
     */
    @Then("each inventory summary's quantities are internally consistent")
    public void eachInventorySummaryIsInternallyConsistent() {
        List<Map<String, Object>> rows = context.lastResponse().jsonPath()
                .getList("payload.inventorySummaries");

        assertThat("No inventory summaries to check", rows, notNullValue());

        for (Map<String, Object> row : rows) {
            Object totalRaw = row.get("totalQuantity");
            if (totalRaw == null) {
                continue;
            }
            int total = ((Number) totalRaw).intValue();

            assertThat("Inventory summary for SKU '" + row.get("sellerSku")
                            + "' reports a negative total quantity",
                    total >= 0, is(true));

            @SuppressWarnings("unchecked")
            Map<String, Object> details = (Map<String, Object>) row.get("inventoryDetails");
            if (details == null) {
                continue;
            }

            int fulfillable = intOrZero(details.get("fulfillableQuantity"));
            assertThat("Inventory summary for SKU '" + row.get("sellerSku")
                            + "' reports " + fulfillable + " fulfillable units but a total of "
                            + total + ". A fulfillable count above the total means stock is "
                            + "being promised that the breakdown does not account for.",
                    fulfillable <= total, is(true));
        }
    }

    // ---- Then: fixed data (stubbed scenarios only) ------------------------

    @Then("the configured seller SKU reports {int} fulfillable units")
    public void theConfiguredSkuReportsFulfillable(int expected) {
        String sellerSku = context.config().testSku();
        Integer actual = context.lastResponse().jsonPath().getInt(
                "payload.inventorySummaries.find { it.sellerSku == '" + sellerSku
                        + "' }.inventoryDetails.fulfillableQuantity");

        assertThat("No inventory summary for seller SKU '" + sellerSku + "'",
                actual, notNullValue());
        assertThat("Wrong fulfillable quantity for '" + sellerSku + "'",
                actual, equalTo(expected));
    }

    // ---- Internals --------------------------------------------------------

    private List<Object> summaries() {
        return context.lastResponse().jsonPath().getList("payload.inventorySummaries");
    }

    private static int intOrZero(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }
}
