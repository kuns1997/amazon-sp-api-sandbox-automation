package com.portfolio.spapi.hooks;

import com.portfolio.spapi.config.ConfigManager;
import com.portfolio.spapi.ui.BrowserSession;
import com.portfolio.spapi.ui.LocalUiServer;
import org.junit.jupiter.api.Assumptions;
import io.cucumber.java.After;
import io.cucumber.java.AfterAll;
import io.cucumber.java.Before;
import io.cucumber.java.Scenario;
import io.qameta.allure.Allure;

import java.io.ByteArrayInputStream;

/**
 * Browser lifecycle for {@code @ui} scenarios.
 *
 * <p>Kept separate from {@link Hooks} so that the ordinary API scenarios — the large
 * majority of this suite — never pay for a browser they do not use, and so a Selenium
 * failure can never take down a run that had nothing to do with the UI.
 *
 * <h2>Evidence on failure</h2>
 * A failed UI assertion says what was not on screen. It does not say what <em>was</em>,
 * and that is usually the more useful half — an error banner where a table was
 * expected, a spinner that never resolved, a layout that pushed the element out of
 * view. So a failing scenario attaches a screenshot and the rendered DOM before the
 * browser is closed, which makes a red CI build diagnosable without anyone reproducing
 * it locally.
 *
 * <p>The screenshot is taken on failure only. Attaching one per passing scenario would
 * inflate the report for no benefit, and the interesting ones would be harder to find.
 */
public class UiHooks {

    private final BrowserSession browser;
    private final LocalUiServer uiServer;

    public UiHooks(BrowserSession browser, LocalUiServer uiServer) {
        this.browser = browser;
        this.uiServer = uiServer;
    }

    /**
     * Starts the dashboard server, then the browser.
     *
     * <p>Order 40 puts this after the credential gate and the WireMock hook in
     * {@link Hooks}, so a {@code @ui} scenario that also needs a stub gets both, in a
     * predictable order.
     */
    @Before(value = "@ui", order = 40)
    public void startDashboardAndBrowser() {
        uiServer.start();
        browser.start();
    }

    /**
     * {@code @shop} scenarios drive a live storefront, so they need a browser but no
     * local dashboard — and they need real shopper credentials.
     *
     * <p>Without those credentials the scenario is <em>skipped</em>, not failed, which is
     * the same contract {@code @sandbox} has. A fresh clone must stay green: these
     * scenarios are the least reliable in the suite by their nature, and a clone that
     * went red on someone else's missing password would teach people to ignore the
     * colour.
     */
    @Before(value = "@shop", order = 40)
    public void startBrowserForStorefront() {
        ConfigManager config = ConfigManager.get();
        Assumptions.assumeTrue(config.hasShopCredentials(), config::missingShopCredentialsMessage);
        browser.start();
    }

    @After(value = "@shop", order = 95)
    public void attachStorefrontEvidence(Scenario scenario) {
        attachBrowserEvidence(scenario);
    }

    @After(value = "@shop", order = 5)
    public void releaseStorefrontBrowser() {
        browser.release();
    }

    @After(value = "@ui", order = 95)
    public void attachBrowserEvidence(Scenario scenario) {
        if (!browser.isRunning()) {
            return;
        }
        Allure.addAttachment("Dashboard URL", "text/plain", uiServer.dashboardUrl());

        if (!scenario.isFailed()) {
            return;
        }

        browser.screenshot().ifPresent(png -> {
            // Attached to Cucumber's own report as well as Allure's, because the two
            // are read by different people and neither reliably includes the other.
            scenario.attach(png, "image/png", "screenshot-on-failure");
            Allure.addAttachment("Screenshot on failure", "image/png",
                    new ByteArrayInputStream(png), ".png");
        });

        browser.pageSource().ifPresent(html -> Allure.addAttachment(
                "Rendered DOM on failure", "text/html", html, ".html"));
    }

    /**
     * Order 5: after evidence is attached, before the WireMock teardown at 0.
     *
     * <p>The dashboard server is stopped but the browser is not — it is shared across
     * the run and closed by a JVM shutdown hook. See {@link BrowserSession} for why.
     */
    @After(value = "@ui", order = 5)
    public void releaseBrowserAndStopDashboard() {
        browser.release();
        uiServer.stop();
    }

    /**
     * Closes the shared browser once every scenario in the run has finished.
     *
     * <p>Without this the JVM keeps ChromeDriver's non-daemon threads alive after the
     * tests pass, Surefire force-kills the fork thirty seconds later, and on Windows the
     * killed process leaves {@code target} locked so the next {@code clean} fails. A
     * green build that cannot be re-run is not really green.
     *
     * <p>Safe when no browser was ever started — the run was filtered to API scenarios,
     * say — because closing a driver that does not exist is a no-op.
     */
    @AfterAll
    public static void closeSharedBrowser() {
        BrowserSession.closeShared();
    }
}
