package com.portfolio.spapi.pages.shop;

import com.portfolio.spapi.pages.BasePage;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.List;
import java.util.Optional;

/**
 * Page object for the local Sandbox Storefront: sign in, catalogue, basket, checkout
 * and the order confirmation.
 *
 * <p>One class rather than five because the storefront is a single document that swaps
 * sections — there is no navigation between pages, so five page objects would each hold
 * a driver pointed at the same DOM and the "which screen am I on" question would leak
 * into the step definitions.
 *
 * <p>Every locator is a {@code data-test} attribute, so nothing here breaks when a
 * colour or a class name changes. That is the difference between this and
 * {@link StorefrontPage}, which drives someone else's markup and is brittle by
 * necessity.
 */
public class StorefrontShopPage extends BasePage {

    public StorefrontShopPage(WebDriver driver) {
        super(driver);
    }

    // ---- Navigation --------------------------------------------------------

    public void open(String baseUrl) {
        driver.get(baseUrl.replaceAll("/$", "") + "/shop");
        waitForVisible("site-title");
    }

    public String title() {
        return textOf("site-title");
    }

    // ---- Sign in -----------------------------------------------------------

    public boolean showsSignInForm() {
        return isVisible("login-view");
    }

    public void signIn(String email, String password) {
        waitForVisible("login-email").sendKeys(email);
        waitForVisible("login-password").sendKeys(password);
        click("login-submit");
    }

    public boolean showsSignInError() {
        return isVisible("login-error");
    }

    public String signInError() {
        return textOf("login-error");
    }

    /**
     * Waits for the session to be established.
     *
     * <p>Sign-in is a fetch, so the greeting and the catalogue both appear after the
     * click returns. Asserting immediately reads the page mid-flight — which passes on a
     * slow machine, where the assertion happens to run late, and fails on a fast CI
     * runner. That asymmetry is worth stating because it is the wrong way round from
     * what people expect, and it is why this waits rather than checks.
     */
    public void waitUntilSignedIn() {
        waitForVisible("greeting");
    }

    /** The header greeting. Waits, so callers on the happy path need not. */
    public Optional<String> greeting() {
        waitUntilSignedIn();
        return Optional.of(textOf("greeting"));
    }

    /**
     * Whether a session exists <em>right now</em>, without waiting.
     *
     * <p>Deliberately non-waiting, unlike {@link #greeting()}. This is what the
     * rejected-password scenario asserts is false, and a waiting version there would
     * spend the full element timeout proving a negative on every run.
     */
    public boolean isSignedIn() {
        return isVisible("greeting");
    }

    // ---- Catalogue ---------------------------------------------------------

    public boolean showsCatalogue() {
        return isVisible("catalog-view");
    }

    /**
     * Waits for the shelf to be stocked, not merely for the panel to be on screen.
     *
     * <p>The catalogue section becomes visible before its fetch resolves, so
     * {@code catalog-view} being displayed says nothing about whether there are products
     * in it. Waiting on the panel and then reading zero cards is the exact race that
     * turned six scenarios red on CI while passing locally.
     */
    private void waitForCatalogue() {
        waitForVisible("catalog-view");
        waitForAtLeast("product-card", 1);
    }

    public int productCount() {
        waitForCatalogue();
        return findAll("product-card").size();
    }

    public List<String> productTitles() {
        waitForCatalogue();
        return findAll("product-title").stream().map(e -> e.getText().trim()).toList();
    }

    /**
     * Adds the first product whose title contains {@code fragment}.
     *
     * <p>Matches on a fragment rather than the whole title so a scenario can say
     * "iPhone 17 Pro" without restating the full catalogue entry, which would make the
     * feature file brittle against a price or capacity change in the fixture.
     */
    public void addToBasket(String fragment) {
        waitForCatalogue();
        String wanted = fragment.toLowerCase(java.util.Locale.ROOT);

        for (WebElement card : findAll("product-card")) {
            String title = card.findElement(testId("product-title")).getText().trim();
            if (title.toLowerCase(java.util.Locale.ROOT).contains(wanted)) {
                card.findElement(testId("add-to-cart")).click();
                return;
            }
        }
        throw new AssertionError("No product title contains \"" + fragment
                + "\". On the shelf: " + productTitles());
    }

    // ---- Basket ------------------------------------------------------------

    public int basketBadge() {
        String text = waitForVisible("cart-badge").getText().trim();
        try {
            return text.isEmpty() ? 0 : Integer.parseInt(text);
        } catch (NumberFormatException notANumber) {
            return 0;
        }
    }

    /** Waits for the badge to settle, since it updates after the click returns. */
    public int waitForBasketBadge(int expected) {
        try {
            wait.until(d -> basketBadge() == expected);
        } catch (org.openqa.selenium.TimeoutException timeout) {
            throw new AssertionError("Basket badge never reached " + expected
                    + "; it shows " + basketBadge(), timeout);
        }
        return basketBadge();
    }

    public void openBasket() {
        click("go-cart");
        waitForVisible("cart-view");
    }

    public int basketRowCount() {
        return findAll("cart-row").size();
    }

    public boolean showsEmptyBasket() {
        return isVisible("cart-empty");
    }

    public String basketTotal() {
        return textOf("cart-total");
    }

    public void removeFirstBasketRow() {
        List<WebElement> rows = findAll("cart-row");
        if (rows.isEmpty()) {
            throw new AssertionError("No basket rows to remove");
        }
        rows.get(0).findElement(testId("cart-row-remove")).click();
    }

    // ---- Checkout ----------------------------------------------------------

    public void proceedToCheckout() {
        click("go-checkout");
        waitForVisible("checkout-view");
    }

    public boolean showsCheckout() {
        return isVisible("checkout-view");
    }

    public String checkoutTotal() {
        return textOf("checkout-total");
    }

    public void enterDeliveryAddress(String name, String address, String postcode) {
        waitForVisible("ship-name").sendKeys(name);
        waitForVisible("ship-address").sendKeys(address);
        waitForVisible("ship-postcode").sendKeys(postcode);
    }

    public void enterCard(String number, String expiry, String cvv) {
        waitForVisible("pay-card").sendKeys(number);
        waitForVisible("pay-expiry").sendKeys(expiry);
        waitForVisible("pay-cvv").sendKeys(cvv);
    }

    /**
     * Places the order.
     *
     * <p>This method exists here and deliberately does not exist on {@link CheckoutPage}.
     * The difference is the whole safety argument: here the "gateway" is a switch
     * statement in {@code LocalUiServer} and nothing is charged, so completing the
     * journey is free. There, it is a real account with a real card.
     */
    public void placeOrder() {
        click("place-order");
    }

    public boolean showsCheckoutError() {
        return isVisible("checkout-error");
    }

    public String checkoutError() {
        return textOf("checkout-error");
    }

    // ---- Confirmation ------------------------------------------------------

    public boolean showsConfirmation() {
        try {
            waitForVisible("confirmation-view");
            return true;
        } catch (AssertionError never) {
            return false;
        }
    }

    public String confirmationHeading() {
        return textOf("confirmation-heading");
    }

    /** The order number on the confirmation screen. Waited for, not assumed. */
    public String orderNumber() {
        waitForVisible("confirmation-view");
        return textOf("order-number");
    }
}
