package com.portfolio.spapi.hooks;

import com.portfolio.spapi.config.ConfigManager;
import com.portfolio.spapi.ui.BrowserSession;
import com.portfolio.spapi.ui.LocalUiServer;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.Scenario;
import io.qameta.allure.Allure;
import org.junit.jupiter.api.Assumptions;

import java.io.ByteArrayInputStream;

/**
 * Browser lifecycle for every scenario that needs one.
 *
 * <p>Three tags need a browser, and they differ only in what else they need:
 *
 * <ul>
 *   <li>{@code @ui} — plus the local dashboard and storefront server;</li>
 *   <li>{@code @shop} — plus real shopper credentials, against a live Amazon;</li>
 *   <li>{@code @external} — nothing else, against saucedemo.com.</li>
 * </ul>
 *
 * <p>The hooks below use tag expressions rather than one copy per tag. Three
 * near-identical {@code @After} methods is how evidence quietly stops being attached
 * for whichever tag someone forgets to add on the fourth.
 *
 * <p>Kept separate from {@link Hooks} so the API scenarios — still the large majority of
 * this suite — never pay for a browser they do not use, and so a Selenium failure cannot
 * take down a run that had nothing to do with the UI.
 *
 * <h2>Evidence on failure</h2>
 * A failed UI assertion says what was not on screen. It does not say what <em>was</em>,
 * and that is usually the more useful half — an error banner where a table was expected,
 * a spinner that never resolved, a challenge page instead of a login. So a failing
 * scenario attaches a screenshot and the rendered DOM before the browser moves on, which
 * makes a red build diagnosable without anyone reproducing it locally.
 *
 * <p>On failure only. A screenshot per passing scenario would inflate the report and
 * bury the interesting ones.
 */
public class UiHooks {

    /** Every tag that needs a browser. */
    private static final String BROWSER_TAGS = "@ui or @shop or @external";

    private final BrowserSession browser;
    private final LocalUiServer uiServer;

    public UiHooks(BrowserSession browser, LocalUiServer uiServer) {
        this.browser = browser;
        this.uiServer = uiServer;
    }

    /**
     * Starts the local server for {@code @ui}, which serves both the dashboard and the
     * storefront.
     *
     * <p>Order 40 puts this after the credential gate and the WireMock hook in
     * {@link Hooks}, so a scenario needing both gets them in a predictable order.
     */
    @Before(value = "@ui", order = 40)
    public void startLocalServer() {
        uiServer.start();
    }

    /**
     * {@code @shop} drives a live storefront and needs real shopper credentials.
     *
     * <p>Without them the scenario is <em>skipped</em>, not failed — the same contract
     * {@code @sandbox} has. A fresh clone must stay green: these are the least reliable
     * scenarios in the suite by their nature, and a clone going red on someone else's
     * missing password teaches people to ignore the colour.
     */
    @Before(value = "@shop", order = 41)
    public void requireShopperCredentials() {
        ConfigManager config = ConfigManager.get();
        Assumptions.assumeTrue(config.hasShopCredentials(), config::missingShopCredentialsMessage);
    }

    @Before(value = BROWSER_TAGS, order = 45)
    public void startBrowser() {
        browser.start();
    }

    @After(value = BROWSER_TAGS, order = 95)
    public void attachBrowserEvidence(Scenario scenario) {
        if (!browser.isRunning()) {
            return;
        }
        if (uiServer.isRunning()) {
            Allure.addAttachment("Dashboard URL", "text/plain", uiServer.dashboardUrl());
        }

        if (!scenario.isFailed()) {
            return;
        }

        browser.screenshot().ifPresent(png -> {
            // Attached to Cucumber's report as well as Allure's, because the two are
            // read by different people and neither reliably includes the other.
            scenario.attach(png, "image/png", "screenshot-on-failure");
            Allure.addAttachment("Screenshot on failure", "image/png",
                    new ByteArrayInputStream(png), ".png");
        });

        browser.pageSource().ifPresent(html -> Allure.addAttachment(
                "Rendered DOM on failure", "text/html", html, ".html"));
    }

    /**
     * Releases the browser for the next scenario and stops the local server.
     *
     * <p>The browser is not closed: it is shared across the run and closed by a JVM
     * shutdown hook. See {@link BrowserSession} for why.
     */
    @After(value = BROWSER_TAGS, order = 5)
    public void releaseBrowserAndStopServer() {
        browser.release();
        uiServer.stop();
    }
}
