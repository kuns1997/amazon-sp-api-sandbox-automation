package com.portfolio.spapi.pages.shop;

import com.portfolio.spapi.pages.BasePage;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;

import java.util.List;
import java.util.Optional;

/**
 * The storefront: header, search, results, product page and cart badge.
 *
 * <p>One page object rather than four, because Amazon's header — search box, cart
 * count, account menu — is present on every one of those screens. Splitting them would
 * mean four classes each re-declaring the same locators, and the "which page am I on"
 * question would move into the step definitions, which is exactly where it does not
 * belong.
 *
 * <p>Every locator here is Amazon's own markup rather than a {@code data-test} hook
 * placed for us, so all of it is subject to change without notice. Where a reasonable
 * fallback exists it is listed, because Amazon serves several layouts depending on
 * device, locale and A/B bucket, and a single selector that works on one of them is a
 * test that fails for half the people who run it.
 */
public class StorefrontPage extends BasePage {

    // ---- Header ------------------------------------------------------------
    private static final By SEARCH_BOX = By.id("twotabsearchtextbox");
    private static final By SEARCH_SUBMIT = By.id("nav-search-submit-button");
    private static final By CART_COUNT = By.id("nav-cart-count");
    private static final By ACCOUNT_LINE = By.id("nav-link-accountList-nav-line-1");
    private static final By SIGN_IN_LINK = By.id("nav-link-accountList");

    // ---- Results -----------------------------------------------------------
    private static final By RESULT_CARD = By.cssSelector("div[data-component-type='s-search-result']");
    private static final By RESULT_TITLE = By.cssSelector("h2 span");
    private static final By RESULT_LINK = By.cssSelector("h2 a, a.a-link-normal.s-no-outline");

    // ---- Product -----------------------------------------------------------
    private static final By PRODUCT_TITLE = By.id("productTitle");
    private static final By ADD_TO_CART = By.id("add-to-cart-button");
    private static final By BUY_NOW = By.id("buy-now-button");

    // ---- Cart --------------------------------------------------------------
    private static final By PROCEED_TO_CHECKOUT =
            By.cssSelector("input[name='proceedToRetailCheckout'], #sc-buy-box-ptc-button input");
    private static final By CART_ITEM = By.cssSelector("div[data-name='Active Items'] div[data-asin]");

    public StorefrontPage(WebDriver driver) {
        super(driver);
    }

    // ---- Navigation --------------------------------------------------------

    public void open(String baseUrl) {
        driver.get(baseUrl);
    }

    public void openSignIn() {
        wait.until(ExpectedConditions.elementToBeClickable(SIGN_IN_LINK)).click();
    }

    /** The "Hello, <name>" line, which is how the header reports a signed-in session. */
    public Optional<String> accountGreeting() {
        List<WebElement> found = driver.findElements(ACCOUNT_LINE);
        return found.isEmpty() ? Optional.empty() : Optional.of(found.get(0).getText().trim());
    }

    /**
     * Whether a shopper is signed in.
     *
     * <p>Reads the greeting rather than the presence of a "Sign in" link: the link stays
     * in the DOM for signed-in users too, so its presence proves nothing.
     */
    public boolean isSignedIn() {
        return accountGreeting()
                .map(greeting -> !greeting.isBlank()
                        && !greeting.toLowerCase(java.util.Locale.ROOT).contains("sign in"))
                .orElse(false);
    }

    // ---- Search ------------------------------------------------------------

    public void search(String term) {
        WebElement box = wait.until(ExpectedConditions.visibilityOfElementLocated(SEARCH_BOX));
        box.clear();
        box.sendKeys(term);
        driver.findElement(SEARCH_SUBMIT).click();
        wait.until(ExpectedConditions.presenceOfElementLocated(RESULT_CARD));
    }

    public int resultCount() {
        return driver.findElements(RESULT_CARD).size();
    }

    public List<String> resultTitles() {
        return driver.findElements(RESULT_CARD).stream()
                .map(card -> {
                    List<WebElement> title = card.findElements(RESULT_TITLE);
                    return title.isEmpty() ? "" : title.get(0).getText().trim();
                })
                .filter(title -> !title.isBlank())
                .toList();
    }

    /**
     * Opens the first result whose title contains every word of {@code term}.
     *
     * @return the title of the product actually opened
     */
    public String openFirstResultMatching(String term) {
        String[] words = term.toLowerCase(java.util.Locale.ROOT).split("\\s+");

        for (WebElement card : driver.findElements(RESULT_CARD)) {
            List<WebElement> titleElements = card.findElements(RESULT_TITLE);
            if (titleElements.isEmpty()) {
                continue;
            }
            String title = titleElements.get(0).getText().trim();
            String haystack = title.toLowerCase(java.util.Locale.ROOT);

            boolean matches = true;
            for (String word : words) {
                if (!haystack.contains(word)) {
                    matches = false;
                    break;
                }
            }
            if (!matches) {
                continue;
            }
            List<WebElement> link = card.findElements(RESULT_LINK);
            if (link.isEmpty()) {
                continue;
            }
            link.get(0).click();
            wait.until(ExpectedConditions.visibilityOfElementLocated(PRODUCT_TITLE));
            return title;
        }

        throw new AssertionError(
                "No search result title contained every word of \"" + term + "\". Titles on "
                        + "screen: " + resultTitles());
    }

    // ---- Product -----------------------------------------------------------

    public String productTitle() {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(PRODUCT_TITLE))
                .getText().trim();
    }

    public boolean canAddToCart() {
        return !driver.findElements(ADD_TO_CART).isEmpty();
    }

    /** True when the listing offers only Buy Now, which skips the cart entirely. */
    public boolean isBuyNowOnly() {
        return driver.findElements(ADD_TO_CART).isEmpty()
                && !driver.findElements(BUY_NOW).isEmpty();
    }

    public void addToCart() {
        wait.until(ExpectedConditions.elementToBeClickable(ADD_TO_CART)).click();
    }

    // ---- Cart --------------------------------------------------------------

    /** The header badge. Returns 0 when it is absent, which is how an empty cart renders. */
    public int cartCount() {
        List<WebElement> badge = driver.findElements(CART_COUNT);
        if (badge.isEmpty()) {
            return 0;
        }
        String text = badge.get(0).getText().trim();
        try {
            return text.isEmpty() ? 0 : Integer.parseInt(text);
        } catch (NumberFormatException notANumber) {
            return 0;
        }
    }

    /** Waits for the badge to reach {@code expected}, since it updates asynchronously. */
    public int waitForCartCount(int expected) {
        try {
            wait.until(driver -> cartCount() == expected);
        } catch (org.openqa.selenium.TimeoutException timeout) {
            throw new AssertionError(
                    "Cart badge never reached " + expected + "; it shows " + cartCount()
                            + ". The item was probably never added.", timeout);
        }
        return cartCount();
    }

    public void openCart(String baseUrl) {
        driver.get(baseUrl.replaceAll("/$", "") + "/gp/cart/view.html");
    }

    public int cartItemCount() {
        return driver.findElements(CART_ITEM).size();
    }

    public void proceedToCheckout() {
        wait.until(ExpectedConditions.elementToBeClickable(PROCEED_TO_CHECKOUT)).click();
    }

    public boolean canProceedToCheckout() {
        return !driver.findElements(PROCEED_TO_CHECKOUT).isEmpty();
    }
}
