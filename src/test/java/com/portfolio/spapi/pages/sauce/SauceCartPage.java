package com.portfolio.spapi.pages.sauce;

import com.portfolio.spapi.pages.BasePage;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;

import java.util.List;

/** The cart, and the door into checkout. */
public class SauceCartPage extends BasePage {

    private static final By CART_ITEM = By.cssSelector(".cart_item");
    private static final By ITEM_NAME = By.cssSelector(".inventory_item_name, [data-test='inventory-item-name']");
    private static final By QUANTITY = By.cssSelector(".cart_quantity");
    private static final By CHECKOUT = By.cssSelector("[data-test='checkout']");
    private static final By CONTINUE_SHOPPING = By.cssSelector("[data-test='continueShopping']");

    public SauceCartPage(WebDriver driver) {
        super(driver);
    }

    public boolean isDisplayed() {
        return !driver.findElements(CHECKOUT).isEmpty();
    }

    public SauceCartPage waitUntilLoaded() {
        wait.until(ExpectedConditions.visibilityOfElementLocated(CHECKOUT));
        return this;
    }

    public int lineCount() {
        return driver.findElements(CART_ITEM).size();
    }

    public List<String> lineNames() {
        return driver.findElements(ITEM_NAME).stream().map(e -> e.getText().trim()).toList();
    }

    /**
     * Total units, which is not the same number as {@link #lineCount()}.
     *
     * <p>Conflating the two is a recurring cart defect: two of one product is one line
     * and two units, and a client that reports the wrong one either shows a duplicate
     * row or undercounts what the shopper is buying.
     */
    public int totalUnits() {
        int units = 0;
        for (WebElement quantity : driver.findElements(QUANTITY)) {
            try {
                units += Integer.parseInt(quantity.getText().trim());
            } catch (NumberFormatException unreadable) {
                // A quantity cell that does not parse is worth nothing to the sum, and
                // the line-count assertion will catch a genuinely broken cart.
            }
        }
        return units;
    }

    public void checkout() {
        wait.until(ExpectedConditions.elementToBeClickable(CHECKOUT)).click();
    }

    public void continueShopping() {
        wait.until(ExpectedConditions.elementToBeClickable(CONTINUE_SHOPPING)).click();
    }
}
