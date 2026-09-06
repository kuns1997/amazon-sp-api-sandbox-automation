package com.portfolio.spapi.pages.shop;

import com.portfolio.spapi.pages.BasePage;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;

import java.util.List;

/**
 * Amazon's two-step sign-in: email, continue, then password.
 *
 * <h2>The password never appears anywhere but the wire</h2>
 * {@link #signIn} takes the password as an argument and passes it straight to
 * {@code sendKeys}. It is never stored on this object, never concatenated into an
 * assertion message, and never written to a log. That matters more here than in the
 * rest of the suite: every other credential in this project is a sandbox token, and
 * this one is a real person's account password.
 *
 * <p>{@link #describeBlocker()} exists for the same reason. When sign-in fails, the
 * useful diagnostic is <em>which wall</em> was hit, and reporting that without echoing
 * the form contents takes deliberate effort.
 *
 * <h2>These locators will rot</h2>
 * Amazon's ids ({@code ap_email}, {@code ap_password}, {@code signInSubmit}) have been
 * stable for years, which is not the same as being a contract. Nothing here is a
 * {@code data-test} attribute placed for our benefit, so any of it can change without
 * notice, and the failure will look like a broken test rather than a moved button.
 * That is an unavoidable property of automating someone else's UI, and it is the main
 * reason these scenarios are excluded from CI.
 */
public class SignInPage extends BasePage {

    private static final By EMAIL = By.id("ap_email");
    private static final By EMAIL_ALT = By.cssSelector("input[type='email'][name='email']");
    private static final By CONTINUE = By.id("continue");
    private static final By PASSWORD = By.id("ap_password");
    private static final By SUBMIT = By.id("signInSubmit");

    /** Walls that stop an automated sign-in. Order matters: most specific first. */
    private static final List<Blocker> BLOCKERS = List.of(
            new Blocker(By.id("auth-captcha-image"), "a CAPTCHA image challenge"),
            new Blocker(By.cssSelector("form[action*='captcha']"), "a CAPTCHA form"),
            new Blocker(By.id("auth-mfa-otpcode"), "a one-time password (2FA) prompt"),
            new Blocker(By.id("auth-error-message-box"), "a rejected credential"),
            new Blocker(By.cssSelector("#cvf-page-content"), "an identity verification challenge"));

    public SignInPage(WebDriver driver) {
        super(driver);
    }

    public boolean isDisplayed() {
        return present(EMAIL) || present(EMAIL_ALT) || present(PASSWORD);
    }

    /**
     * Completes both steps of the sign-in form.
     *
     * <p>The email step is skipped when the page already shows a password field, which
     * happens for a remembered account.
     */
    public void signIn(String email, String password) {
        if (present(EMAIL) || present(EMAIL_ALT)) {
            WebElement emailField = present(EMAIL)
                    ? wait.until(ExpectedConditions.visibilityOfElementLocated(EMAIL))
                    : wait.until(ExpectedConditions.visibilityOfElementLocated(EMAIL_ALT));
            emailField.clear();
            emailField.sendKeys(email);

            if (present(CONTINUE)) {
                driver.findElement(CONTINUE).click();
            }
        }

        WebElement passwordField =
                wait.until(ExpectedConditions.visibilityOfElementLocated(PASSWORD));
        passwordField.clear();
        passwordField.sendKeys(password);

        wait.until(ExpectedConditions.elementToBeClickable(SUBMIT)).click();
    }

    /**
     * Names the wall the sign-in hit, or empty when none is on screen.
     *
     * <p>Deliberately returns a description rather than the page text: the page text at
     * this point can contain the email address that was typed, and a failure message is
     * exactly the sort of string that ends up pasted into a ticket.
     */
    public java.util.Optional<String> describeBlocker() {
        return BLOCKERS.stream()
                .filter(blocker -> present(blocker.locator))
                .map(blocker -> blocker.description)
                .findFirst();
    }

    private boolean present(By locator) {
        return !driver.findElements(locator).isEmpty();
    }

    private record Blocker(By locator, String description) {
    }
}
