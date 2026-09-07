package com.portfolio.spapi.pages.sauce;

import com.portfolio.spapi.pages.BasePage;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.ui.ExpectedConditions;

/**
 * saucedemo.com sign-in.
 *
 * <p>Unlike {@link com.portfolio.spapi.pages.shop.SignInPage}, which drives Amazon,
 * everything here is addressed by {@code data-test} attributes that Sauce Labs put
 * there deliberately. That is the whole difference between automating a site built to
 * be automated and one that is not, and it shows up as the difference between a suite
 * that stays green and one that rots.
 *
 * <p>The credentials are published on the login page itself. They are committed for
 * that reason and no other.
 */
public class SauceLoginPage extends BasePage {

    private static final By USERNAME = By.id("user-name");
    private static final By PASSWORD = By.id("password");
    private static final By SUBMIT = By.id("login-button");
    private static final By ERROR = By.cssSelector("[data-test='error']");

    public SauceLoginPage(WebDriver driver) {
        super(driver);
    }

    public SauceLoginPage open(String baseUrl) {
        driver.get(baseUrl);
        wait.until(ExpectedConditions.visibilityOfElementLocated(USERNAME));
        return this;
    }

    public void signIn(String username, String password) {
        driver.findElement(USERNAME).clear();
        driver.findElement(USERNAME).sendKeys(username);
        driver.findElement(PASSWORD).clear();
        driver.findElement(PASSWORD).sendKeys(password);
        driver.findElement(SUBMIT).click();
    }

    public boolean showsError() {
        return !driver.findElements(ERROR).isEmpty();
    }

    /** Waits for the error, so the rejection path does not race the page. */
    public String errorMessage() {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(ERROR)).getText().trim();
    }

    public boolean isDisplayed() {
        return !driver.findElements(USERNAME).isEmpty();
    }
}
