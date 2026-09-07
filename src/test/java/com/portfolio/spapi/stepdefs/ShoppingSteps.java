package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.config.ConfigManager;
import com.portfolio.spapi.context.TestContext;
import com.portfolio.spapi.pages.shop.CheckoutPage;
import com.portfolio.spapi.pages.shop.SignInPage;
import com.portfolio.spapi.pages.shop.StorefrontPage;
import com.portfolio.spapi.ui.BrowserSession;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;

/**
 * The shopper journey: sign in, search, open a product, add it to the basket, and
 * reach the order review screen.
 *
 * <h2>What this is and is not</h2>
 * It is a real end-to-end UI journey against a live storefront, and the hardest part of
 * it is not the clicking — it is failing <em>informatively</em>. Amazon has a dozen ways
 * to interrupt an automated session, and a scenario that reports "element not found"
 * when the real answer is "a CAPTCHA appeared" wastes an afternoon. Every step below
 * that can be blocked names the blocker.
 *
 * <p>It is not a purchase. The journey stops at the review screen by construction: the
 * page object has no method that clicks the final button. See {@link CheckoutPage}.
 *
 * <h2>The password</h2>
 * Read from the environment at the moment it is typed, passed straight to the form, and
 * never held on a field, never interpolated into a message, never logged. Assertion
 * messages in this class are written on the assumption they will be pasted into a
 * ticket by someone in a hurry.
 */
public class ShoppingSteps {

    private static final String OPENED_PRODUCT = "shop.openedProductTitle";

    private final TestContext context;
    private final BrowserSession browser;

    private StorefrontPage storefront;
    private SignInPage signIn;
    private CheckoutPage checkout;

    public ShoppingSteps(TestContext context, BrowserSession browser) {
        this.context = context;
        this.browser = browser;
    }

    // Page objects are built lazily: PicoContainer constructs every step class it can
    // reach for every scenario, including the many that never start a browser.
    private StorefrontPage storefront() {
        if (storefront == null) {
            storefront = new StorefrontPage(browser.driver());
        }
        return storefront;
    }

    private SignInPage signInPage() {
        if (signIn == null) {
            signIn = new SignInPage(browser.driver());
        }
        return signIn;
    }

    private CheckoutPage checkout() {
        if (checkout == null) {
            checkout = new CheckoutPage(browser.driver());
        }
        return checkout;
    }

    private ConfigManager config() {
        return context.config();
    }

    // ---- Given -------------------------------------------------------------

    @Given("the shopper opens the storefront")
    public void theShopperOpensTheStorefront() {
        storefront().open(config().shopBaseUrl());
    }

    @Given("the shopper is signed in")
    public void theShopperIsSignedIn() {
        theShopperOpensTheStorefront();
        theShopperSignsIn();
        theShopperIsRecognisedByName();
    }

    // ---- When --------------------------------------------------------------

    @When("the shopper signs in with their account")
    public void theShopperSignsIn() {
        storefront().openSignIn();

        assertThat("The sign-in page never appeared after clicking the account link. "
                        + "Amazon may have served a different layout, or redirected.",
                signInPage().isDisplayed(), is(true));

        // Read at the point of use and passed straight through: never stored on this
        // object, so it cannot end up in a toString() or a debugger screenshot.
        signInPage().signIn(config().shopUserEmail(), config().shopUserPassword());

        signInPage().describeBlocker().ifPresent(blocker -> {
            throw new AssertionError(
                    "Sign-in was interrupted by " + blocker + ". This is expected against a "
                            + "live storefront: Amazon challenges automated sessions, and no "
                            + "part of this suite attempts to defeat that. Complete the "
                            + "challenge manually in a headed run "
                            + "(-DSP_API_UI_HEADLESS=false), then re-run.");
        });
    }

    @When("the shopper searches for the configured product")
    public void theShopperSearchesForTheConfiguredProduct() {
        storefront().search(config().shopSearchTerm());
    }

    @When("the shopper opens the first matching product")
    public void theShopperOpensTheFirstMatchingProduct() {
        String opened = storefront().openFirstResultMatching(config().shopSearchTerm());
        context.put(OPENED_PRODUCT, opened);
    }

    @When("the shopper adds the product to their basket")
    public void theShopperAddsTheProductToTheirBasket() {
        if (storefront().isBuyNowOnly()) {
            throw new AssertionError(
                    "This listing offers only Buy Now, with no Add to Cart. Buy Now goes "
                            + "straight to a one-click purchase, which this suite will not "
                            + "automate. Choose a different SHOP_SEARCH_TERM.");
        }
        assertThat("No Add to Cart button on the product page. The item may be out of "
                        + "stock, or sold only by third parties.",
                storefront().canAddToCart(), is(true));

        storefront().addToCart();
    }

    @When("the shopper opens their basket")
    public void theShopperOpensTheirBasket() {
        storefront().openCart(config().shopBaseUrl());
    }

    @When("the shopper proceeds to checkout")
    public void theShopperProceedsToCheckout() {
        assertThat("No Proceed to Checkout control in the basket, so the journey cannot "
                        + "continue. The basket is probably empty.",
                storefront().canProceedToCheckout(), is(true));

        storefront().proceedToCheckout();
    }

    // ---- Then --------------------------------------------------------------

    @Then("the shopper is recognised by name")
    public void theShopperIsRecognisedByName() {
        assertThat("The header does not show a signed-in greeting, so the session did "
                        + "not survive sign-in. Note this asserts the greeting rather than "
                        + "the absence of a Sign in link, which stays in the DOM either way.",
                storefront().isSignedIn(), is(true));
    }

    @Then("the search returns at least {int} result(s)")
    public void theSearchReturnsAtLeastResults(int minimum) {
        assertThat("Too few search results for \"" + config().shopSearchTerm() + "\"",
                storefront().resultCount(), greaterThan(minimum - 1));
    }

    @Then("the opened product matches what was searched for")
    public void theOpenedProductMatchesTheSearch() {
        String opened = context.get(OPENED_PRODUCT, String.class);
        String onPage = storefront().productTitle();

        assertThat("The product page title does not match the result that was clicked. "
                        + "Clicked: \"" + opened + "\". Landed on: \"" + onPage + "\".",
                onPage.toLowerCase(java.util.Locale.ROOT)
                        .contains(firstWord(opened).toLowerCase(java.util.Locale.ROOT)), is(true));
    }

    @Then("the basket holds {int} item(s)")
    public void theBasketHoldsItems(int expected) {
        assertThat("Wrong number of items in the basket",
                storefront().waitForCartCount(expected), equalTo(expected));
    }

    @Then("the shopper reaches the order review screen")
    public void theShopperReachesTheOrderReviewScreen() {
        checkout().describeInterruption().ifPresent(interruption -> {
            throw new AssertionError(
                    "Checkout was interrupted (page mentions \"" + interruption + "\") rather "
                            + "than showing the review screen. URL: " + checkout().currentUrl());
        });

        assertThat("Never reached the order review screen: no order-placing control is "
                        + "present. URL: " + checkout().currentUrl(),
                checkout().isOnReviewScreen(), is(true));
    }

    @Then("the order summary and delivery address are shown")
    public void theOrderSummaryAndAddressAreShown() {
        assertThat("The review screen shows no order summary, so the shopper cannot see "
                        + "what they are about to pay", checkout().showsOrderSummary(), is(true));
        assertThat("The review screen shows no delivery address, so the shopper cannot "
                        + "see where it is going", checkout().showsDeliveryAddress(), is(true));
    }

    /**
     * The strongest safe claim about a purchase journey.
     *
     * <p>Asserts the shopper is one deliberate human click from ordering, and stops.
     * Nothing in this suite clicks that button; see {@link CheckoutPage}.
     */
    @Then("the order is ready to be placed but is not placed")
    public void theOrderIsReadyButNotPlaced() {
        assertThat("The order-placing control is present but disabled, so the journey did "
                        + "not actually complete. Something upstream -- address, payment, or "
                        + "stock -- is unresolved.",
                checkout().isReadyToPlaceOrder(), is(true));
    }

    private static String firstWord(String text) {
        String trimmed = text == null ? "" : text.strip();
        int space = trimmed.indexOf(' ');
        return space < 0 ? trimmed : trimmed.substring(0, space);
    }
}
