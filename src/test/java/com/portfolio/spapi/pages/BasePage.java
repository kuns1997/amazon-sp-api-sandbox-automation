package com.portfolio.spapi.pages;

import com.portfolio.spapi.config.ConfigManager;
import org.openqa.selenium.By;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.time.Duration;
import java.util.List;

/**
 * Shared behaviour for every page object: waiting, locating, and reading text.
 *
 * <h2>Waits, not sleeps</h2>
 * Every wait here is explicit and states the condition it is waiting for. There is no
 * {@code Thread.sleep} anywhere in this package, and no implicit wait configured on the
 * driver. A sleep is a guess about how slow a machine is: too short and the suite is
 * flaky, too long and it is slow, and it is usually both at once on different machines.
 * An explicit wait finishes the instant the condition holds and fails with a message
 * naming what never appeared.
 *
 * <h2>Locators are data-test attributes</h2>
 * Page objects locate by {@code data-test="..."} rather than by CSS class, tag order or
 * visible text. Classes change when a designer changes a colour; text changes when a
 * copywriter changes a word; neither is a behaviour change, and neither should turn a
 * suite red. A {@code data-test} attribute exists only for this purpose, so editing one
 * is a deliberate act.
 */
public abstract class BasePage {

    protected final WebDriver driver;
    protected final WebDriverWait wait;

    protected BasePage(WebDriver driver) {
        this.driver = driver;
        this.wait = new WebDriverWait(
                driver, Duration.ofMillis(ConfigManager.get().uiWaitTimeoutMs()));
    }

    /** Locator for a {@code data-test} hook. The only locator strategy used here. */
    protected static By testId(String name) {
        return By.cssSelector("[data-test='" + name + "']");
    }

    // ---- Waiting ----------------------------------------------------------

    protected WebElement waitForVisible(String testId) {
        try {
            return wait.until(ExpectedConditions.visibilityOfElementLocated(testId(testId)));
        } catch (org.openqa.selenium.TimeoutException timeout) {
            throw new AssertionError(
                    "Timed out waiting for [data-test='" + testId + "'] to become visible after "
                            + ConfigManager.get().uiWaitTimeoutMs() + "ms. Either the element never "
                            + "rendered, or it rendered hidden.", timeout);
        }
    }

    protected void waitForClickable(String testId) {
        try {
            wait.until(ExpectedConditions.elementToBeClickable(testId(testId)));
        } catch (org.openqa.selenium.TimeoutException timeout) {
            throw new AssertionError(
                    "Timed out waiting for [data-test='" + testId + "'] to become clickable.",
                    timeout);
        }
    }

    /**
     * Waits for at least {@code minimum} matching elements.
     *
     * <p>Needed because the rows are appended by script after the fetch resolves.
     * Asserting on the row count without waiting for it is the classic UI-test race:
     * it passes on a fast machine and fails on a loaded CI runner, and looks like
     * flakiness rather than a missing wait.
     */
    protected List<WebElement> waitForAtLeast(String testId, int minimum) {
        try {
            return wait.until(ExpectedConditions
                    .numberOfElementsToBeMoreThan(testId(testId), minimum - 1));
        } catch (org.openqa.selenium.TimeoutException timeout) {
            throw new AssertionError(
                    "Timed out waiting for at least " + minimum + " [data-test='" + testId
                            + "'] element(s). Found " + findAll(testId).size() + ".", timeout);
        }
    }

    // ---- Reading ----------------------------------------------------------

    protected List<WebElement> findAll(String testId) {
        return driver.findElements(testId(testId));
    }

    protected String textOf(String testId) {
        return waitForVisible(testId).getText().trim();
    }

    /**
     * Whether an element is present <em>and</em> visible.
     *
     * <p>Both halves matter: the dashboard hides its panels with the {@code hidden}
     * attribute rather than removing them, so "is in the DOM" would be true for a table
     * the user cannot see, and an assertion built on it would pass for the wrong reason.
     */
    protected boolean isVisible(String testId) {
        try {
            List<WebElement> found = findAll(testId);
            return !found.isEmpty() && found.get(0).isDisplayed();
        } catch (NoSuchElementException | org.openqa.selenium.StaleElementReferenceException absent) {
            return false;
        }
    }

    protected void click(String testId) {
        waitForClickable(testId);
        waitForVisible(testId).click();
    }
}
