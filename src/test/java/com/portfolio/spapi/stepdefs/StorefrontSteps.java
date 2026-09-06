package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.clients.OrdersClient;
import com.portfolio.spapi.context.TestContext;
import com.portfolio.spapi.pages.shop.StorefrontShopPage;
import com.portfolio.spapi.ui.BrowserSession;
import com.portfolio.spapi.ui.LocalUiServer;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;

import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.notNullValue;

/**
 * The complete purchase journey on the local storefront, ending in a placed order.
 *
 * <h2>Why this scenario is the valuable one</h2>
 * It is the only place in the suite where a browser and the API assert on the
 * <em>same</em> fact. Selenium drives sign-in through checkout and reads the order
 * number off the confirmation screen; REST Assured then calls
 * {@code GET /orders/v0/orders} and asserts that exact id came back.
 *
 * <p>Neither half is sufficient alone, and the gap between them is where real defects
 * live. A confirmation page proves the UI rendered a success message — an order that
 * failed to persist renders exactly the same screen. An API assertion proves an order
 * exists — but not that any customer could ever have placed it. Only the pair proves
 * the journey worked.
 *
 * <h2>The payment is not real</h2>
 * The "gateway" is a prefix check in {@link LocalUiServer}: one card number is accepted
 * and one is declined. Nothing is charged, which is precisely why placing the order is
 * automated here and refused against a live storefront.
 */
public class StorefrontSteps {

    private static final String ORDER_NUMBER = "shop.orderNumber";

    private final TestContext context;
    private final BrowserSession browser;
    private final LocalUiServer uiServer;

    private StorefrontShopPage shop;

    public StorefrontSteps(TestContext context, BrowserSession browser, LocalUiServer uiServer) {
        this.context = context;
        this.browser = browser;
        this.uiServer = uiServer;
    }

    private StorefrontShopPage shop() {
        if (shop == null) {
            shop = new StorefrontShopPage(browser.driver());
        }
        return shop;
    }

    // ---- Given -------------------------------------------------------------

    @Given("the customer opens the storefront")
    public void theCustomerOpensTheStorefront() {
        shop().open(uiServer.baseUrl());
    }

    @Given("the customer is signed in to the storefront")
    public void theCustomerIsSignedIn() {
        theCustomerOpensTheStorefront();
        theCustomerSignsInWithValidCredentials();
        // Waits rather than checks: sign-in is a fetch, so the session is not visible
        // the instant the click returns.
        shop().waitUntilSignedIn();
    }

    @Given("the customer has {string} in their basket")
    public void theCustomerHasItemInBasket(String product) {
        theCustomerIsSignedIn();
        shop().addToBasket(product);
        shop().waitForBasketBadge(1);
    }

    // ---- When: sign in ------------------------------------------------------

    @When("the customer signs in with valid credentials")
    public void theCustomerSignsInWithValidCredentials() {
        shop().signIn(context.config().shopLocalEmail(), context.config().shopLocalPassword());
    }

    @When("the customer signs in with the wrong password")
    public void theCustomerSignsInWithTheWrongPassword() {
        shop().signIn(context.config().shopLocalEmail(), "not-the-right-password");
    }

    // ---- When: shopping -----------------------------------------------------

    @When("the customer adds {string} to their basket")
    public void theCustomerAddsToBasket(String product) {
        shop().addToBasket(product);
    }

    @When("the customer opens their basket")
    public void theCustomerOpensTheirBasket() {
        shop().openBasket();
    }

    @When("the customer removes the first item from their basket")
    public void theCustomerRemovesTheFirstItem() {
        shop().removeFirstBasketRow();
    }

    @When("the customer proceeds to checkout")
    public void theCustomerProceedsToCheckout() {
        shop().proceedToCheckout();
    }

    @When("the customer enters their delivery address")
    public void theCustomerEntersTheirDeliveryAddress() {
        shop().enterDeliveryAddress("Sandbox Shopper", "1 Test Street, Testville", "SW1A 1AA");
    }

    @When("the customer enters a card that will be accepted")
    public void theCustomerEntersAnAcceptedCard() {
        shop().enterCard(LocalUiServer.TEST_CARD, "12/30", "123");
    }

    @When("the customer enters a card that will be declined")
    public void theCustomerEntersADeclinedCard() {
        shop().enterCard(LocalUiServer.DECLINED_CARD_PREFIX + "000000000000", "12/30", "123");
    }

    @When("the customer places the order")
    public void theCustomerPlacesTheOrder() {
        shop().placeOrder();
    }

    // ---- Then: UI -----------------------------------------------------------

    @Then("the storefront greets the customer by name")
    public void theStorefrontGreetsTheCustomer() {
        assertThat("No greeting in the header, so the session did not start",
                shop().greeting().orElse(""), containsString(context.config().shopLocalName()));
    }

    @Then("the storefront refuses the sign in")
    public void theStorefrontRefusesTheSignIn() {
        assertThat("A wrong password was accepted. A login form that accepts anything "
                        + "makes its own happy-path test meaningless.",
                shop().showsSignInError(), is(true));
        assertThat("The customer is signed in despite a rejected password",
                shop().isSignedIn(), is(false));
    }

    @Then("the catalogue shows {int} products")
    public void theCatalogueShowsProducts(int expected) {
        assertThat("Wrong number of products on the shelf",
                shop().productCount(), equalTo(expected));
    }

    @Then("the basket badge shows {int}")
    public void theBasketBadgeShows(int expected) {
        assertThat("Wrong basket badge", shop().waitForBasketBadge(expected), equalTo(expected));
    }

    @Then("the basket holds {int} line(s)")
    public void theBasketHoldsLines(int expected) {
        assertThat("Wrong number of basket lines", shop().basketRowCount(), equalTo(expected));
    }

    @Then("the basket is empty")
    public void theBasketIsEmpty() {
        assertThat("The basket still shows lines", shop().basketRowCount(), equalTo(0));
        assertThat("No empty-basket message, so the customer sees a blank panel and "
                        + "cannot tell it from a broken page",
                shop().showsEmptyBasket(), is(true));
    }

    @Then("the checkout total matches the basket total")
    public void theCheckoutTotalMatchesTheBasket() {
        String basket = context.get("shop.basketTotal", String.class);
        assertThat("The total changed between the basket and checkout, which is how a "
                        + "customer ends up paying a different number than they agreed to",
                shop().checkoutTotal(), equalTo(basket));
    }

    @When("the customer notes the basket total")
    public void theCustomerNotesTheBasketTotal() {
        context.put("shop.basketTotal", shop().basketTotal());
    }

    @Then("the order is confirmed on screen")
    public void theOrderIsConfirmedOnScreen() {
        assertThat("No confirmation screen after placing the order",
                shop().showsConfirmation(), is(true));
        assertThat("Confirmation screen does not actually confirm anything",
                shop().confirmationHeading().toLowerCase(java.util.Locale.ROOT),
                containsString("order is placed"));
    }

    @Then("the confirmation shows an order number")
    public void theConfirmationShowsAnOrderNumber() {
        String orderNumber = shop().orderNumber();
        context.put(ORDER_NUMBER, orderNumber);

        assertThat("The confirmation screen shows no order number, so the customer has "
                        + "nothing to quote if the order goes wrong",
                orderNumber, notNullValue());
        assertThat("Order number is not in the expected format: '" + orderNumber + "'",
                orderNumber, matchesPattern("SANDBOX-ORDER-\\d{4}"));
    }

    @Then("the payment is declined with a message")
    public void thePaymentIsDeclinedWithAMessage() {
        assertThat("A declined card produced no error, so the customer would think the "
                        + "order succeeded", shop().showsCheckoutError(), is(true));
        assertThat("The decline message does not say what went wrong",
                shop().checkoutError().toLowerCase(java.util.Locale.ROOT),
                containsString("declined"));
    }

    @Then("no order was placed")
    public void noOrderWasPlaced() {
        assertThat("An order was recorded despite the payment failing. That is the worst "
                        + "outcome of the two: the customer sees an error and the seller "
                        + "sees an order.",
                uiServer.placedOrders(), is(List.of()));
    }

    // ---- Then: the API half ------------------------------------------------

    /**
     * The assertion that makes this an end-to-end test rather than a UI test.
     *
     * <p>Reads the order back through the same Orders API the rest of this suite
     * exercises, and asserts the id from the confirmation screen is in the response.
     */
    @Then("the order appears in the Orders API")
    public void theOrderAppearsInTheOrdersApi() {
        String expected = context.get(ORDER_NUMBER, String.class);

        context.overrideBaseUrl(uiServer.baseUrl());
        Response response = new OrdersClient(context).getOrders("ANY");

        assertThat("The Orders API did not return 200 after an order was placed",
                response.statusCode(), equalTo(200));

        List<String> ids = response.jsonPath().getList("payload.Orders.AmazonOrderId");

        assertThat("No orders in the API response at all, so the order the UI confirmed "
                        + "never reached the backend. This is exactly the defect a "
                        + "confirmation-page-only test cannot see.", ids, notNullValue());
        assertThat("Order " + expected + " was confirmed on screen but is not in the API "
                        + "response. Returned: " + ids, ids, hasItem(expected));
    }

    @Then("the order is reported as unshipped by the API")
    public void theOrderIsReportedAsUnshipped() {
        List<String> statuses =
                context.lastResponse().jsonPath().getList("payload.Orders.OrderStatus");

        assertThat("No order statuses in the API response", statuses, notNullValue());
        assertThat("A freshly placed order should be awaiting shipment",
                statuses, hasItem("Unshipped"));
    }
}
