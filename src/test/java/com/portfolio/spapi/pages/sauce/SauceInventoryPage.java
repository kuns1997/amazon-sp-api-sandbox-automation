package com.portfolio.spapi.pages.sauce;

import com.portfolio.spapi.pages.BasePage;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;

import java.util.List;
import java.util.Locale;

/**
 * The product listing, and the cart badge that lives in its header.
 *
 * <p>The badge is the interesting part. It is <em>absent</em> from the DOM when the
 * cart is empty rather than showing a zero, so {@link #cartBadge()} returns 0 for a
 * missing element. A page object that threw there would make "the cart starts empty"
 * unassertable, which is the state most worth asserting before adding anything.
 */
public class SauceInventoryPage extends BasePage {

    private static final By ITEM = By.cssSelector(".inventory_item");
    private static final By ITEM_NAME = By.cssSelector(".inventory_item_name, [data-test='inventory-item-name']");
    private static final By ADD_BUTTON = By.cssSelector("button[data-test^='add-to-cart']");
    private static final By REMOVE_BUTTON = By.cssSelector("button[data-test^='remove']");
    private static final By CART_LINK = By.cssSelector(".shopping_cart_link");
    private static final By CART_BADGE = By.cssSelector(".shopping_cart_badge");
    private static final By SORT = By.cssSelector("[data-test='product-sort-container']");

    public SauceInventoryPage(WebDriver driver) {
        super(driver);
    }

    public boolean isDisplayed() {
        return !driver.findElements(SORT).isEmpty() || !driver.findElements(ITEM).isEmpty();
    }

    public SauceInventoryPage waitUntilLoaded() {
        wait.until(ExpectedConditions.numberOfElementsToBeMoreThan(ITEM, 0));
        return this;
    }

    public int productCount() {
        return driver.findElements(ITEM).size();
    }

    public List<String> productNames() {
        return driver.findElements(ITEM_NAME).stream().map(e -> e.getText().trim()).toList();
    }

    /** Adds the product whose name matches {@code name}, case-insensitively. */
    public void addToCart(String name) {
        itemNamed(name).findElement(ADD_BUTTON).click();
    }

    public void removeFromCart(String name) {
        itemNamed(name).findElement(REMOVE_BUTTON).click();
    }

    /**
     * Whether the named product's button now offers removal.
     *
     * <p>Worth asserting separately from the badge: the badge is global state, while
     * this proves the specific tile the shopper clicked changed. A page that increments
     * the badge without flipping the button leaves the shopper able to add twice.
     */
    public boolean showsRemoveFor(String name) {
        return !itemNamed(name).findElements(REMOVE_BUTTON).isEmpty();
    }

    /** 0 when the badge is absent, which is how an empty cart renders. */
    public int cartBadge() {
        List<WebElement> badge = driver.findElements(CART_BADGE);
        if (badge.isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(badge.get(0).getText().trim());
        } catch (NumberFormatException notANumber) {
            return 0;
        }
    }

    public int waitForCartBadge(int expected) {
        try {
            wait.until(d -> cartBadge() == expected);
        } catch (org.openqa.selenium.TimeoutException timeout) {
            throw new AssertionError("Cart badge never reached " + expected
                    + "; it shows " + cartBadge(), timeout);
        }
        return cartBadge();
    }

    public void openCart() {
        wait.until(ExpectedConditions.elementToBeClickable(CART_LINK)).click();
    }

    private WebElement itemNamed(String name) {
        String wanted = name.toLowerCase(Locale.ROOT);

        for (WebElement item : driver.findElements(ITEM)) {
            List<WebElement> label = item.findElements(ITEM_NAME);
            if (!label.isEmpty()
                    && label.get(0).getText().trim().toLowerCase(Locale.ROOT).contains(wanted)) {
                return item;
            }
        }
        throw new AssertionError("No product named \"" + name + "\" on the shelf. On offer: "
                + productNames());
    }
}
