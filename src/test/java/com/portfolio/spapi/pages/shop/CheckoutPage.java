package com.portfolio.spapi.pages.shop;

import com.portfolio.spapi.pages.BasePage;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;

import java.util.List;
import java.util.Locale;

/**
 * The checkout funnel, up to but never through the final button.
 *
 * <h2>There is no placeOrder() method, and that is the design</h2>
 * This class can tell you that the shopper reached the review screen and that the
 * order-placing control is present and enabled. It cannot click it, because there is no
 * method here that does.
 *
 * <p>That is a deliberate limit rather than an omission. Every other assertion in this
 * suite is reversible — a stubbed 429, a sandbox order that was never real. Clicking
 * "Place your order" on a live retail account spends real money on real hardware and
 * ships it to a real address, and a test suite is precisely the kind of thing that gets
 * run again by accident, in a loop, by CI, at 3am. The safe place to stop is one click
 * before that, and the safe way to enforce stopping is to not write the method.
 *
 * <p>What is asserted instead is the thing worth asserting: that the journey completed,
 * the basket survived it, and the shopper is one deliberate human click from ordering.
 */
public class CheckoutPage extends BasePage {

    private static final By PLACE_ORDER = By.cssSelector(
            "input[name='placeYourOrder1'], #placeOrder, #submitOrderButtonId input, "
                    + "input[aria-labelledby='submitOrderButtonId-announce']");

    private static final By ORDER_SUMMARY = By.cssSelector(
            "#subtotals, #order-summary, .order-summary, #spc-orders");

    private static final By ADDRESS_BLOCK = By.cssSelector(
            "#addressList, .displayAddressDiv, #shipToInsertionNode");

    private static final By PAYMENT_BLOCK = By.cssSelector(
            "#payment, #apx-security-code-form, #pp-hMoVjm-56");

    /** Signs that Amazon interrupted checkout rather than showing the review screen. */
    private static final List<String> INTERRUPTIONS = List.of(
            "sign in", "enter the characters", "verify your identity",
            "something went wrong", "not a robot");

    public CheckoutPage(WebDriver driver) {
        super(driver);
    }

    /**
     * Whether this looks like the order review screen.
     *
     * <p>Requires the order-placing control to be present. A summary block alone is not
     * enough: the same markup appears mid-funnel, and a scenario that passed on it would
     * be claiming the shopper reached a screen they never saw.
     */
    public boolean isOnReviewScreen() {
        return !driver.findElements(PLACE_ORDER).isEmpty();
    }

    public boolean showsOrderSummary() {
        return !driver.findElements(ORDER_SUMMARY).isEmpty();
    }

    public boolean showsDeliveryAddress() {
        return !driver.findElements(ADDRESS_BLOCK).isEmpty();
    }

    public boolean showsPaymentSection() {
        return !driver.findElements(PAYMENT_BLOCK).isEmpty();
    }

    /**
     * True when the order could be placed by a human right now.
     *
     * <p>The strongest safe claim this suite can make about a purchase journey: the
     * shopper got all the way here, and nothing is blocking the final step.
     */
    public boolean isReadyToPlaceOrder() {
        return driver.findElements(PLACE_ORDER).stream().anyMatch(button -> {
            try {
                return button.isDisplayed() && button.isEnabled();
            } catch (RuntimeException stale) {
                return false;
            }
        });
    }

    /** Names an interruption Amazon threw up instead of the review screen. */
    public java.util.Optional<String> describeInterruption() {
        String page;
        try {
            page = driver.getPageSource().toLowerCase(Locale.ROOT);
        } catch (RuntimeException unavailable) {
            return java.util.Optional.empty();
        }
        return INTERRUPTIONS.stream().filter(page::contains).findFirst();
    }

    public String currentUrl() {
        return driver.getCurrentUrl();
    }
}
