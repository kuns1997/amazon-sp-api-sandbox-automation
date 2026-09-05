package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.clients.SellersClient;
import com.portfolio.spapi.context.TestContext;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;

import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.empty;

/**
 * Sellers API steps.
 *
 * <p>Marketplace participations is the cheapest proof that a freshly minted token is
 * actually usable. Asserting only that LWA returned 200 would leave the more common
 * failure untested: a token that parses fine but is scoped to nothing, which then
 * surfaces as a confusing 403 from whichever endpoint the suite happens to call next.
 */
public class SellersSteps {

    private final TestContext context;
    private final SellersClient sellers;

    public SellersSteps(TestContext context) {
        this.context = context;
        this.sellers = new SellersClient(context);
    }

    @When("the seller requests their marketplace participations")
    public void theSellerRequestsTheirMarketplaceParticipations() {
        sellers.getMarketplaceParticipations();
    }

    @Then("at least one marketplace participation is returned")
    public void atLeastOneMarketplaceParticipationIsReturned() {
        List<Object> payload = context.lastResponse().jsonPath().getList("payload");
        assertThat("Expected at least one marketplace participation", payload, not(empty()));
    }

    @Then("the configured marketplace is present in the participation list")
    public void theConfiguredMarketplaceIsPresent() {
        String expected = context.config().marketplaceId();
        List<String> ids = context.lastResponse().jsonPath().getList("payload.marketplace.id");

        assertThat("Configured marketplace " + expected + " is not among the authorised marketplaces "
                        + ids + ". The token is valid but scoped elsewhere.",
                ids, hasItem(expected));
    }
}
