package com.portfolio.spapi.pages;

import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.List;
import java.util.Optional;

/**
 * Page object for the Seller Dashboard.
 *
 * <p>Exposes what an operator can <em>do</em> and what they can <em>see</em>, and
 * nothing about how either is implemented. No {@code By}, {@code WebElement} or wait
 * ever leaves this class, so a change to the markup is a change to this file alone and
 * never to a step definition or a feature file. That is the entire value of the
 * pattern; a "page object" that returns {@code WebElement}s has only moved the
 * locators, not encapsulated them.
 *
 * <p>Every accessor returns a value the step layer can assert on directly — a count, a
 * status string, an {@link Optional} for something that may legitimately be absent —
 * rather than something the caller has to interrogate further.
 */
public class SellerDashboardPage extends BasePage {

    public SellerDashboardPage(WebDriver driver) {
        super(driver);
    }

    // ---- Navigation -------------------------------------------------------

    public SellerDashboardPage open(String dashboardUrl) {
        driver.get(dashboardUrl);
        waitForVisible("page-title");
        return this;
    }

    public String title() {
        return textOf("page-title");
    }

    // ---- Actions ----------------------------------------------------------

    public SellerDashboardPage loadOrders() {
        click("load-orders");
        return this;
    }

    public SellerDashboardPage loadInventory() {
        click("load-inventory");
        return this;
    }

    public SellerDashboardPage simulateApiFailure() {
        click("simulate-failure");
        return this;
    }

    // ---- Orders -----------------------------------------------------------

    /**
     * Waits for the orders table to finish rendering, then reports its row count.
     *
     * <p>Takes the expected count so it can wait for it. A bare {@code orderRowCount()}
     * would have to guess when rendering was finished, and would usually guess "now" —
     * which is the race that makes UI suites intermittently red.
     */
    public int waitForOrderRows(int expected) {
        if (expected > 0) {
            waitForAtLeast("order-row", expected);
        }
        return findAll("order-row").size();
    }

    public int orderRowCount() {
        return findAll("order-row").size();
    }

    public List<String> orderIds() {
        return findAll("order-row").stream()
                .map(row -> row.getAttribute("data-order-id"))
                .toList();
    }

    /** The status pill text for one order, or empty when that order is not on screen. */
    public Optional<String> statusOf(String orderId) {
        return rowFor(orderId).map(row ->
                row.findElement(testId("order-status")).getText().trim());
    }

    public Optional<String> fulfilmentChannelOf(String orderId) {
        return rowFor(orderId).map(row ->
                row.findElement(testId("order-channel")).getText().trim());
    }

    public boolean showsOrdersTable() {
        return isVisible("orders-table");
    }

    // ---- Inventory --------------------------------------------------------

    public int waitForInventoryRows(int expected) {
        if (expected > 0) {
            waitForAtLeast("inventory-row", expected);
        }
        return findAll("inventory-row").size();
    }

    public List<String> sellerSkus() {
        return findAll("inventory-row").stream()
                .map(row -> row.getAttribute("data-seller-sku"))
                .toList();
    }

    public boolean showsInventoryTable() {
        return isVisible("inventory-table");
    }

    // ---- States -----------------------------------------------------------

    public boolean showsEmptyState() {
        return isVisible("empty-state");
    }

    public boolean showsErrorBanner() {
        return isVisible("error-banner");
    }

    /** Waits for the error banner rather than assuming it is already painted. */
    public String errorMessage() {
        return textOf("error-banner");
    }

    public String rowCountLabel() {
        return textOf("row-count");
    }

    // ---- Internals --------------------------------------------------------

    private Optional<WebElement> rowFor(String orderId) {
        return findAll("order-row").stream()
                .filter(row -> orderId.equals(row.getAttribute("data-order-id")))
                .findFirst();
    }
}
