package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.clients.OrdersClient;
import com.portfolio.spapi.config.SandboxCase;
import com.portfolio.spapi.context.TestContext;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;

import java.util.Set;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

/**
 * Fulfilment-status steps, reading a single order.
 *
 * <p>Fulfilment coverage rides on Orders rather than on a separate shipping API,
 * because the two documented sandbox order cases already give two genuinely different
 * states: {@link SandboxCase#ORDER_MFN_UNSHIPPED} is merchant-fulfilled and still
 * unshipped, {@link SandboxCase#ORDER_AFN_SHIPPED} is Amazon-fulfilled and already
 * shipped. That is a real divergence, not two spellings of the same one.
 *
 * <p>The divergence is what matters. An MFN order carries an
 * {@code EasyShipShipmentStatus}; a shipped AFN order does not carry one at all. A
 * client written against only the first shape reads a null and, depending on how
 * carelessly it was written, either throws or reports the order as un-shipped. So the
 * absence is asserted as deliberately as the presence.
 */
public class FulfilmentSteps {

    /**
     * Statuses that mean the seller still owes the buyer a shipment.
     *
     * <p>Named rather than inlined because the distinction drives real behaviour: these
     * are the orders a seller must act on, and a new status appearing on either side of
     * this line changes what an integration should do about it.
     */
    private static final Set<String> OUTSTANDING = Set.of(
            "PendingAvailability", "Pending", "Unshipped", "PartiallyShipped");

    private final TestContext context;
    private final OrdersClient orders;

    public FulfilmentSteps(TestContext context) {
        this.context = context;
        this.orders = new OrdersClient(context);
    }

    // ---- When -------------------------------------------------------------

    @When("the seller requests order detail for the {string} case")
    public void theSellerRequestsOrderDetail(String caseName) {
        orders.getOrder(SandboxCase.valueOfLabel(caseName));
    }

    // ---- Then: fulfilment state -------------------------------------------

    @Then("the order is fulfilled by {string}")
    public void theOrderIsFulfilledBy(String expectedChannel) {
        String actual = context.lastResponse().jsonPath()
                .getString("payload.FulfillmentChannel");

        assertThat("No FulfillmentChannel on the order. It decides whether the seller "
                        + "or Amazon ships, so a client cannot route the order without it.",
                actual, notNullValue());
        assertThat("Wrong fulfilment channel", actual, equalTo(expectedChannel));
    }

    @Then("the order status is {string}")
    public void theOrderStatusIs(String expectedStatus) {
        String actual = context.lastResponse().jsonPath().getString("payload.OrderStatus");

        assertThat("No OrderStatus on the order", actual, notNullValue());
        assertThat("Wrong order status", actual, equalTo(expectedStatus));
    }

    @Then("the order still owes the buyer a shipment")
    public void theOrderStillOwesAShipment() {
        Response response = context.lastResponse();
        String status = response.jsonPath().getString("payload.OrderStatus");
        int unshipped = response.jsonPath().getInt("payload.NumberOfItemsUnshipped");

        assertThat("Order status '" + status + "' is not one that leaves a shipment "
                        + "outstanding, so this order needs no seller action",
                OUTSTANDING.contains(status), is(true));
        assertThat("The order is marked as owing a shipment but reports no unshipped "
                        + "items, so status and item counts contradict each other",
                unshipped, greaterThan(0));
    }

    @Then("the order has been shipped in full")
    public void theOrderHasBeenShippedInFull() {
        Response response = context.lastResponse();
        String status = response.jsonPath().getString("payload.OrderStatus");
        int shipped = response.jsonPath().getInt("payload.NumberOfItemsShipped");
        int unshipped = response.jsonPath().getInt("payload.NumberOfItemsUnshipped");

        assertThat("Expected a shipped order", status, equalTo("Shipped"));
        assertThat("An order marked Shipped reports no shipped items", shipped, greaterThan(0));
        assertThat("An order marked Shipped still has " + unshipped + " item(s) "
                        + "outstanding, so the status overstates what actually went out",
                unshipped, equalTo(0));
    }

    // ---- Then: the divergence between the two states ----------------------

    @Then("the order reports an Easy Ship status of {string}")
    public void theOrderReportsAnEasyShipStatus(String expected) {
        String actual = context.lastResponse().jsonPath()
                .getString("payload.EasyShipShipmentStatus");

        assertThat("No EasyShipShipmentStatus on a merchant-fulfilled order that should "
                        + "carry one", actual, notNullValue());
        assertThat("Wrong Easy Ship status", actual, equalTo(expected));
    }

    /**
     * The absence half of the contract. See the class comment.
     */
    @Then("the order reports no Easy Ship status")
    public void theOrderReportsNoEasyShipStatus() {
        assertThat("An Amazon-fulfilled order carried an EasyShipShipmentStatus. Easy "
                        + "Ship is a merchant-fulfilled programme, so this is either a "
                        + "contract change or the wrong order came back.",
                context.lastResponse().jsonPath().getString("payload.EasyShipShipmentStatus"),
                nullValue());
    }

    @Then("the order total is priced in {string}")
    public void theOrderTotalIsPricedIn(String currencyCode) {
        Response response = context.lastResponse();
        String actual = response.jsonPath().getString("payload.OrderTotal.CurrencyCode");
        String amount = response.jsonPath().getString("payload.OrderTotal.Amount");

        assertThat("No currency on the order total. An amount without a currency is not "
                        + "a price.", actual, notNullValue());
        assertThat("Wrong currency on the order total", actual, equalTo(currencyCode));
        assertThat("Order total has a currency but no amount",
                amount != null && !amount.isBlank(), is(true));
    }

    @Then("the order carries an Amazon order id")
    public void theOrderCarriesAnAmazonOrderId() {
        String id = context.lastResponse().jsonPath().getString("payload.AmazonOrderId");

        assertThat("No AmazonOrderId on the order detail response", id, notNullValue());
        assertThat("AmazonOrderId is present but blank", id.isBlank(), is(false));
    }
}
