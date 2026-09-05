package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.config.ConfigManager;
import com.portfolio.spapi.pages.SellerDashboardPage;
import com.portfolio.spapi.ui.BrowserSession;
import com.portfolio.spapi.ui.LocalUiServer;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;

/**
 * Steps for the Seller Dashboard.
 *
 * <p>Note what is absent: no {@code By}, no {@code WebElement}, no wait, no
 * {@code driver}. Every one of those lives in {@link SellerDashboardPage}. A step
 * definition that reaches for a locator has quietly become a second page object, and
 * the next markup change then has two places to break instead of one.
 *
 * <p>The page object is created lazily rather than in the constructor, because
 * PicoContainer builds every step class it can reach for every scenario — including the
 * ones with no browser — and constructing a page object needs a live driver.
 */
public class DashboardSteps {

    private final BrowserSession browser;
    private final LocalUiServer uiServer;

    private SellerDashboardPage dashboard;

    public DashboardSteps(BrowserSession browser, LocalUiServer uiServer) {
        this.browser = browser;
        this.uiServer = uiServer;
    }

    private SellerDashboardPage dashboard() {
        if (dashboard == null) {
            dashboard = new SellerDashboardPage(browser.driver());
        }
        return dashboard;
    }

    // ---- Given ------------------------------------------------------------

    @Given("the seller opens the dashboard")
    public void theSellerOpensTheDashboard() {
        dashboard().open(uiServer.dashboardUrl());
    }

    @Given("the seller has no orders in the window")
    public void theSellerHasNoOrders() {
        uiServer.serveEmptyOrders();
    }

    // ---- When -------------------------------------------------------------

    @When("the seller loads their orders")
    public void theSellerLoadsTheirOrders() {
        dashboard().loadOrders();
    }

    @When("the seller loads their inventory")
    public void theSellerLoadsTheirInventory() {
        dashboard().loadInventory();
    }

    @When("the orders API fails while the dashboard is open")
    public void theOrdersApiFails() {
        dashboard().simulateApiFailure();
    }

    // ---- Then: the page itself --------------------------------------------

    @Then("the dashboard is titled {string}")
    public void theDashboardIsTitled(String expected) {
        assertThat("Wrong dashboard heading", dashboard().title(), equalTo(expected));
    }

    // ---- Then: orders -----------------------------------------------------

    @Then("the dashboard shows {int} order(s)")
    public void theDashboardShowsOrders(int expected) {
        assertThat("Wrong number of order rows rendered",
                dashboard().waitForOrderRows(expected), equalTo(expected));
    }

    @Then("the dashboard lists order {string}")
    public void theDashboardListsOrder(String orderId) {
        assertThat("Order " + orderId + " was not rendered. On screen: "
                        + dashboard().orderIds(),
                dashboard().orderIds(), hasItem(orderId));
    }

    /**
     * The assertion that makes this a UI test rather than a screenshot.
     *
     * <p>It checks that a specific field of a specific record reached a specific place
     * on screen. A row count proves rendering happened; this proves it rendered the
     * right thing, which is where a mapping bug — reading {@code OrderStatus} from the
     * wrong record, or off by one row — actually shows up.
     */
    @Then("order {string} is shown as {string}")
    public void orderIsShownAs(String orderId, String expectedStatus) {
        String actual = dashboard().statusOf(orderId).orElseThrow(() -> new AssertionError(
                "Order " + orderId + " is not on screen at all, so its status cannot be "
                        + "checked. Rendered orders: " + dashboard().orderIds()));

        assertThat("Wrong status rendered for order " + orderId, actual, equalTo(expectedStatus));
    }

    @Then("order {string} is shown as fulfilled by {string}")
    public void orderIsShownAsFulfilledBy(String orderId, String expectedChannel) {
        String actual = dashboard().fulfilmentChannelOf(orderId).orElseThrow(() ->
                new AssertionError("Order " + orderId + " is not on screen. Rendered: "
                        + dashboard().orderIds()));

        assertThat("Wrong fulfilment channel rendered for order " + orderId,
                actual, equalTo(expectedChannel));
    }

    @Then("the dashboard reports {string}")
    public void theDashboardReports(String expectedLabel) {
        assertThat("Wrong summary label under the table",
                dashboard().rowCountLabel(), equalTo(expectedLabel));
    }

    // ---- Then: inventory --------------------------------------------------

    @Then("the dashboard shows {int} stocked SKU(s)")
    public void theDashboardShowsStockedSkus(int expected) {
        assertThat("Wrong number of inventory rows rendered",
                dashboard().waitForInventoryRows(expected), equalTo(expected));
    }

    @Then("the dashboard lists the configured seller SKU")
    public void theDashboardListsTheConfiguredSellerSku() {
        String sku = ConfigManager.get().testSku();

        assertThat("SKU " + sku + " was not rendered. On screen: " + dashboard().sellerSkus(),
                dashboard().sellerSkus(), hasItem(sku));
    }

    // ---- Then: empty and error states -------------------------------------

    /**
     * An empty result is a normal answer and must look like one.
     *
     * <p>The failure this guards against is a dashboard that renders an empty table with
     * headers and no explanation, leaving an operator unable to tell "no orders today"
     * from "this page is broken".
     */
    @Then("the dashboard explains that there are no orders")
    public void theDashboardExplainsThereAreNoOrders() {
        assertThat("No empty-state message was shown for a seller with no orders",
                dashboard().showsEmptyState(), is(true));
        assertThat("The orders table was left on screen alongside the empty state, which "
                        + "shows an operator a table with nothing in it",
                dashboard().showsOrdersTable(), is(false));
    }

    @Then("the dashboard shows an error banner")
    public void theDashboardShowsAnErrorBanner() {
        assertThat("The API failed and the dashboard showed no error at all, so an "
                        + "operator sees a blank page and assumes there is no data",
                dashboard().showsErrorBanner(), is(true));
    }

    /**
     * An error message has to be actionable.
     *
     * <p>"Something went wrong" tells an operator nothing they can act on or escalate.
     * Surfacing the API's own error code is what turns a support ticket into a fix.
     */
    @Then("the error banner names the underlying API error {string}")
    public void theErrorBannerNamesTheApiError(String expectedCode) {
        String message = dashboard().errorMessage();

        assertThat("The error banner did not name the underlying API failure, so the "
                        + "operator cannot tell throttling from an outage. Banner read: '"
                        + message + "'",
                message, containsString(expectedCode));
    }

    @Then("no order table is shown")
    public void noOrderTableIsShown() {
        assertThat("A failed load still left an orders table on screen, which shows stale "
                        + "or empty data as though it were current",
                dashboard().showsOrdersTable(), is(false));
    }
}
