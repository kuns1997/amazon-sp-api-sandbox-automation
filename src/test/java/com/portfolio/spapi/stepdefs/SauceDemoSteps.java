package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.config.ConfigManager;
import com.portfolio.spapi.context.TestContext;
import com.portfolio.spapi.pages.sauce.SauceCartPage;
import com.portfolio.spapi.pages.sauce.SauceCheckoutPage;
import com.portfolio.spapi.pages.sauce.SauceInventoryPage;
import com.portfolio.spapi.pages.sauce.SauceLoginPage;
import com.portfolio.spapi.ui.BrowserSession;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;

/**
 * The saucedemo.com purchase journey, sign-in through completed order.
 *
 * <h2>Why this suite is here alongside the local storefront</h2>
 * They prove different things. The local storefront is hermetic and can be
 * cross-checked through the Orders API, so it belongs in CI. saucedemo is somebody
 * else's deployed site: it exercises real network latency, a real page load, and markup
 * this repository does not control. That is a different kind of confidence, and it is
 * the reason this is tagged {@code @external} and excluded from CI — a suite whose green
 * depends on a third party being up is not a signal anyone should gate a merge on.
 *
 * <p>The order <em>is</em> completed here, unlike the Amazon flow. Sauce Labs publish
 * the site to be automated and nothing is charged, so there is nothing to protect
 * against.
 */
public class SauceDemoSteps {

    private static final String TOTAL_LABEL = "sauce.totalLabel";

    private final TestContext context;
    private final BrowserSession browser;

    private SauceLoginPage login;
    private SauceInventoryPage inventory;
    private SauceCartPage cart;
    private SauceCheckoutPage checkout;

    public SauceDemoSteps(TestContext context, BrowserSession browser) {
        this.context = context;
        this.browser = browser;
    }

    // Built lazily: PicoContainer constructs every step class it can reach, including
    // for the many scenarios that never open a browser.
    private SauceLoginPage login() {
        if (login == null) {
            login = new SauceLoginPage(browser.driver());
        }
        return login;
    }

    private SauceInventoryPage inventory() {
        if (inventory == null) {
            inventory = new SauceInventoryPage(browser.driver());
        }
        return inventory;
    }

    private SauceCartPage cart() {
        if (cart == null) {
            cart = new SauceCartPage(browser.driver());
        }
        return cart;
    }

    private SauceCheckoutPage checkout() {
        if (checkout == null) {
            checkout = new SauceCheckoutPage(browser.driver());
        }
        return checkout;
    }

    private ConfigManager config() {
        return context.config();
    }

    // ---- Given -------------------------------------------------------------

    @Given("the shopper opens the demo shop")
    public void theShopperOpensTheDemoShop() {
        login().open(config().sauceBaseUrl());
    }

    @Given("the shopper is signed in to the demo shop")
    public void theShopperIsSignedInToTheDemoShop() {
        theShopperOpensTheDemoShop();
        login().signIn(config().sauceUser(), config().saucePassword());
        inventory().waitUntilLoaded();
    }

    @Given("the shopper has the demo product in their cart")
    public void theShopperHasTheDemoProductInTheirCart() {
        theShopperIsSignedInToTheDemoShop();
        inventory().addToCart(config().sauceProduct());
        inventory().waitForCartBadge(1);
    }

    // ---- When: sign in ------------------------------------------------------

    @When("the shopper signs in to the demo shop")
    public void theShopperSignsIn() {
        login().signIn(config().sauceUser(), config().saucePassword());
    }

    @When("a locked out shopper tries to sign in")
    public void aLockedOutShopperTriesToSignIn() {
        login().signIn(config().sauceLockedUser(), config().saucePassword());
    }

    @When("the shopper signs in with the wrong password to the demo shop")
    public void theShopperSignsInWithTheWrongPassword() {
        login().signIn(config().sauceUser(), "definitely-not-the-password");
    }

    // ---- When: shopping -----------------------------------------------------

    @When("the shopper adds the demo product to the cart")
    public void theShopperAddsTheDemoProduct() {
        inventory().addToCart(config().sauceProduct());
    }

    @When("the shopper removes the demo product from the cart")
    public void theShopperRemovesTheDemoProduct() {
        inventory().removeFromCart(config().sauceProduct());
    }

    @When("the shopper opens the cart")
    public void theShopperOpensTheCart() {
        inventory().openCart();
        cart().waitUntilLoaded();
    }

    @When("the shopper starts checkout")
    public void theShopperStartsCheckout() {
        cart().checkout();
        checkout().waitForDetailsForm();
    }

    @When("the shopper enters their checkout details")
    public void theShopperEntersCheckoutDetails() {
        checkout().enterDetails("Sandbox", "Shopper", "SW1A 1AA");
        checkout().continueToOverview();
    }

    @When("the shopper submits checkout with no postcode")
    public void theShopperSubmitsCheckoutWithNoPostcode() {
        checkout().enterDetails("Sandbox", "Shopper", "");
        checkout().continueToOverview();
    }

    @When("the shopper notes the order total")
    public void theShopperNotesTheOrderTotal() {
        context.put(TOTAL_LABEL, checkout().totalLabel());
    }

    @When("the shopper finishes the order")
    public void theShopperFinishesTheOrder() {
        checkout().finish();
    }

    // ---- Then: sign in ------------------------------------------------------

    @Then("the demo shop shows the product listing")
    public void theDemoShopShowsTheProductListing() {
        inventory().waitUntilLoaded();
        assertThat("The product listing never appeared after sign-in",
                inventory().isDisplayed(), is(true));
        assertThat("The listing is empty, so sign-in landed somewhere unexpected",
                inventory().productCount(), greaterThan(0));
    }

    @Then("the demo shop refuses the sign in")
    public void theDemoShopRefusesTheSignIn() {
        assertThat("No error shown for a rejected sign-in", login().showsError(), is(true));
        assertThat("The shopper reached the listing despite a rejected sign-in",
                login().isDisplayed(), is(true));
    }

    @Then("the error explains the account is locked")
    public void theErrorExplainsTheAccountIsLocked() {
        assertThat("A locked account should say so rather than looking like a typo. "
                        + "Banner read: '" + login().errorMessage() + "'",
                login().errorMessage().toLowerCase(java.util.Locale.ROOT),
                containsString("locked out"));
    }

    // ---- Then: cart ---------------------------------------------------------

    @Then("the demo cart badge shows {int}")
    public void theDemoCartBadgeShows(int expected) {
        assertThat("Wrong cart badge",
                inventory().waitForCartBadge(expected), equalTo(expected));
    }

    @Then("the demo cart badge is empty")
    public void theDemoCartBadgeIsEmpty() {
        assertThat("The badge still shows a count after the cart was emptied",
                inventory().waitForCartBadge(0), equalTo(0));
    }

    @Then("the product tile offers to remove it")
    public void theProductTileOffersToRemoveIt() {
        assertThat("The tile still offers Add after the product was added, so a shopper "
                        + "can add the same item twice without noticing",
                inventory().showsRemoveFor(config().sauceProduct()), is(true));
    }

    @Then("the demo cart holds {int} line(s)")
    public void theDemoCartHoldsLines(int expected) {
        assertThat("Wrong number of cart lines", cart().lineCount(), equalTo(expected));
    }

    @Then("the demo cart holds {int} unit(s)")
    public void theDemoCartHoldsUnits(int expected) {
        assertThat("Wrong number of units in the cart", cart().totalUnits(), equalTo(expected));
    }

    @Then("the demo cart lists the demo product")
    public void theDemoCartListsTheDemoProduct() {
        assertThat("The product added is not in the cart. Cart holds: " + cart().lineNames(),
                cart().lineNames(), hasItem(containsString(config().sauceProduct())));
    }

    // ---- Then: checkout -----------------------------------------------------

    @Then("the checkout overview shows a total")
    public void theCheckoutOverviewShowsATotal() {
        checkout().waitForOverview();

        assertThat("No total on the checkout overview, so the shopper cannot see what "
                        + "they are about to pay", checkout().totalLabel(), containsString("Total"));
        assertThat("The total is present but carries no amount",
                checkout().totalLabel(), not(equalTo("Total: ")));
    }

    @Then("the checkout overview shows a subtotal")
    public void theCheckoutOverviewShowsASubtotal() {
        assertThat("No item subtotal on the overview",
                checkout().subtotalLabel(), containsString("Item total"));
    }

    @Then("checkout is refused with a message")
    public void checkoutIsRefusedWithAMessage() {
        assertThat("Checkout accepted a form with a required field missing",
                checkout().showsError(), is(true));
        assertThat("The refusal does not say which field is missing. Banner read: '"
                        + checkout().errorMessage() + "'",
                checkout().errorMessage().toLowerCase(java.util.Locale.ROOT),
                containsString("postal code"));
    }

    @Then("the order is completed")
    public void theOrderIsCompleted() {
        assertThat("No confirmation screen after finishing the order",
                checkout().showsConfirmation(), is(true));
        assertThat("The confirmation does not actually thank the shopper for an order",
                checkout().confirmationHeading().toLowerCase(java.util.Locale.ROOT),
                containsString("thank you for your order"));
    }

    @Then("the confirmation explains what happens next")
    public void theConfirmationExplainsWhatHappensNext() {
        assertThat("The confirmation says the order succeeded but not what follows, "
                        + "which leaves the shopper with nothing to expect",
                checkout().confirmationText().isBlank(), is(false));
    }
}
