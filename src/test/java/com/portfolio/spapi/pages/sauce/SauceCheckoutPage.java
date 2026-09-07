package com.portfolio.spapi.pages.sauce;

import com.portfolio.spapi.pages.BasePage;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.ui.ExpectedConditions;

/**
 * Checkout: the details form, the overview, and the completed order.
 *
 * <p>Three screens in one page object because they are one linear funnel with no way
 * back into the middle of it — splitting them would produce three classes whose only
 * job is to hand off to the next.
 *
 * <p>Unlike {@link com.portfolio.spapi.pages.shop.CheckoutPage}, this one does have a
 * {@link #finish()} that completes the order, because saucedemo exists to be checked
 * out of and nothing is charged. That contrast is the whole reason both classes are in
 * this repo: the safety limit is a property of the target, not of the framework.
 */
public class SauceCheckoutPage extends BasePage {

    // ---- Step one: details -------------------------------------------------
    private static final By FIRST_NAME = By.cssSelector("[data-test='firstName']");
    private static final By LAST_NAME = By.cssSelector("[data-test='lastName']");
    private static final By POSTCODE = By.cssSelector("[data-test='postalCode']");
    private static final By CONTINUE = By.cssSelector("[data-test='continue']");
    private static final By ERROR = By.cssSelector("[data-test='error']");

    // ---- Step two: overview ------------------------------------------------
    private static final By SUMMARY_TOTAL = By.cssSelector(".summary_total_label");
    private static final By SUMMARY_SUBTOTAL = By.cssSelector(".summary_subtotal_label");
    private static final By FINISH = By.cssSelector("[data-test='finish']");

    // ---- Step three: complete ----------------------------------------------
    private static final By COMPLETE_HEADER =
            By.cssSelector("[data-test='complete-header'], .complete-header");
    private static final By COMPLETE_TEXT =
            By.cssSelector("[data-test='complete-text'], .complete-text");

    public SauceCheckoutPage(WebDriver driver) {
        super(driver);
    }

    // ---- Details -----------------------------------------------------------

    public boolean showsDetailsForm() {
        return !driver.findElements(FIRST_NAME).isEmpty();
    }

    public SauceCheckoutPage waitForDetailsForm() {
        wait.until(ExpectedConditions.visibilityOfElementLocated(FIRST_NAME));
        return this;
    }

    public void enterDetails(String firstName, String lastName, String postcode) {
        waitForDetailsForm();
        typeInto(FIRST_NAME, firstName);
        typeInto(LAST_NAME, lastName);
        typeInto(POSTCODE, postcode);
    }

    public void continueToOverview() {
        wait.until(ExpectedConditions.elementToBeClickable(CONTINUE)).click();
    }

    public boolean showsError() {
        return !driver.findElements(ERROR).isEmpty();
    }

    public String errorMessage() {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(ERROR)).getText().trim();
    }

    // ---- Overview ----------------------------------------------------------

    public SauceCheckoutPage waitForOverview() {
        wait.until(ExpectedConditions.visibilityOfElementLocated(FINISH));
        return this;
    }

    public boolean showsOverview() {
        return !driver.findElements(FINISH).isEmpty();
    }

    /** e.g. "Total: $32.39". Returned raw so a scenario can assert on the label too. */
    public String totalLabel() {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(SUMMARY_TOTAL))
                .getText().trim();
    }

    public String subtotalLabel() {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(SUMMARY_SUBTOTAL))
                .getText().trim();
    }

    public void finish() {
        wait.until(ExpectedConditions.elementToBeClickable(FINISH)).click();
    }

    // ---- Complete ----------------------------------------------------------

    public boolean showsConfirmation() {
        try {
            wait.until(ExpectedConditions.visibilityOfElementLocated(COMPLETE_HEADER));
            return true;
        } catch (org.openqa.selenium.TimeoutException never) {
            return false;
        }
    }

    public String confirmationHeading() {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(COMPLETE_HEADER))
                .getText().trim();
    }

    public String confirmationText() {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(COMPLETE_TEXT))
                .getText().trim();
    }

    private void typeInto(By locator, String text) {
        var field = wait.until(ExpectedConditions.visibilityOfElementLocated(locator));
        field.clear();
        field.sendKeys(text);
    }
}
