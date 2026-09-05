package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.clients.CatalogClient;
import com.portfolio.spapi.context.TestContext;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;

import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.empty;

/**
 * Catalog Items v2022-04-01 steps.
 *
 * <p>The assertion worth reading here is {@link #theCatalogPayloadIsAtTheTopLevel()}.
 * Catalog returns {@code {"numberOfResults":…,"items":[…]}} at the top level, while
 * Orders and Sellers nest everything under {@code payload}. That inconsistency between
 * SP-API versions is a genuine source of parsing bugs — a client that assumes one
 * shape reads {@code null} from the other and reports "no results" rather than
 * failing — so it is pinned rather than assumed.
 */
public class CatalogSteps {

    private final TestContext context;
    private final CatalogClient catalog;

    public CatalogSteps(TestContext context) {
        this.context = context;
        this.catalog = new CatalogClient(context);
    }

    // ---- When -------------------------------------------------------------

    @When("the seller searches the catalog for the sandbox keywords")
    public void theSellerSearchesForSandboxKeywords() {
        catalog.searchSandboxKeywords();
    }

    @When("the seller searches the catalog without a marketplace")
    public void theSellerSearchesWithoutAMarketplace() {
        catalog.searchWithoutMarketplace(context.config().testKeywords());
    }

    @When("the seller looks up the configured catalog item")
    public void theSellerLooksUpTheConfiguredCatalogItem() {
        catalog.getItemByAsin(context.config().testAsin());
    }

    @When("the seller looks up an ASIN that Amazon does not hold")
    public void theSellerLooksUpAnUnknownAsin() {
        catalog.getItemByAsin(context.config().unknownAsin());
    }

    // ---- Then: search results ---------------------------------------------

    @Then("the catalog search returns {int} result(s)")
    public void theCatalogSearchReturnsResults(int expected) {
        Response response = context.lastResponse();
        Integer count = response.jsonPath().getInt("numberOfResults");

        assertThat("No 'numberOfResults' in the catalog response. Catalog reports its "
                        + "count at the top level, not under 'payload'.",
                count, notNullValue());
        assertThat("Wrong number of catalog results", count, equalTo(expected));
    }

    /**
     * {@code numberOfResults} and the length of {@code items} must agree.
     *
     * <p>They are two independent claims about the same answer, and a client that
     * paginates on the count while reading the array will silently drop or duplicate
     * items when they diverge.
     */
    @Then("the reported result count matches the number of items returned")
    public void theReportedCountMatchesTheItems() {
        Response response = context.lastResponse();
        int reported = response.jsonPath().getInt("numberOfResults");
        List<Object> items = response.jsonPath().getList("items");

        assertThat("No 'items' array in the catalog response", items, notNullValue());
        assertThat("The catalog reported " + reported + " results but returned "
                        + items.size() + " items. A client that trusts the count will "
                        + "read past the end of the array or stop short of it.",
                items.size(), equalTo(reported));
    }

    @Then("the catalog results include the configured ASIN")
    public void theCatalogResultsIncludeTheConfiguredAsin() {
        String asin = context.config().testAsin();
        List<String> asins = context.lastResponse().jsonPath().getList("items.asin");

        assertThat("No ASINs in the catalog response", asins, notNullValue());
        assertThat("Expected ASIN " + asin + " among " + asins, asins, hasItem(asin));
    }

    @Then("every catalog result carries an ASIN")
    public void everyCatalogResultCarriesAnAsin() {
        List<String> asins = context.lastResponse().jsonPath().getList("items.asin");

        assertThat("No items to check", asins, is(not(empty())));
        asins.forEach(asin -> assertThat(
                "A catalog item came back with a blank ASIN, which cannot be looked up",
                asin != null && !asin.isBlank(), is(true)));
    }

    /**
     * Guards the top-level payload shape described in the class comment.
     */
    @Then("the catalog payload is at the top level rather than under payload")
    public void theCatalogPayloadIsAtTheTopLevel() {
        Response response = context.lastResponse();

        assertThat("Catalog responses put 'items' at the top level. Finding it absent "
                        + "means either the contract moved or the client is reading the "
                        + "wrong node.",
                response.jsonPath().getList("items"), notNullValue());
        assertThat("Catalog wrapped its response in a 'payload' node, which Orders and "
                        + "Sellers do but Catalog does not. That is a contract change.",
                response.jsonPath().get("payload"), nullValue());
    }

    // ---- Then: single item ------------------------------------------------

    @Then("the catalog item has the configured ASIN")
    public void theCatalogItemHasTheConfiguredAsin() {
        String expected = context.config().testAsin();
        String actual = context.lastResponse().jsonPath().getString("asin");

        assertThat("No 'asin' on the catalog item response", actual, notNullValue());
        assertThat("Looked up one ASIN and got another back", actual, equalTo(expected));
    }

    @Then("the catalog item reports a brand and an item name")
    public void theCatalogItemReportsBrandAndName() {
        Response response = context.lastResponse();
        List<String> brands = response.jsonPath().getList("summaries.brand");
        List<String> names = response.jsonPath().getList("summaries.itemName");

        assertThat("No summaries block on the catalog item", brands, notNullValue());
        assertThat("Catalog item has no brand in any marketplace summary",
                brands.stream().anyMatch(b -> b != null && !b.isBlank()), is(true));
        assertThat("Catalog item has no item name in any marketplace summary",
                names.stream().anyMatch(n -> n != null && !n.isBlank()), is(true));
    }

    /**
     * Counts identifiers across every marketplace block rather than only the first.
     *
     * <p>The response nests them two deep — a list of marketplaces, each holding its own
     * list of identifiers — so reading {@code identifiers[0]} would quietly report zero
     * for an item listed in a marketplace other than the one that happened to sort first.
     */
    @Then("the catalog item lists at least {int} identifier(s)")
    public void theCatalogItemListsIdentifiers(int minimum) {
        List<List<Object>> perMarketplace = context.lastResponse().jsonPath()
                .getList("identifiers.identifiers");

        assertThat("No identifiers block on the catalog item", perMarketplace, notNullValue());

        int total = perMarketplace.stream()
                .filter(java.util.Objects::nonNull)
                .mapToInt(List::size)
                .sum();

        assertThat("Too few identifiers to correlate this item with a seller's own "
                        + "catalogue: found " + total + " across " + perMarketplace.size()
                        + " marketplace block(s)",
                total, greaterThanOrEqualTo(minimum));
    }
}
