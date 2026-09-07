package com.portfolio.spapi.ui;

import com.portfolio.spapi.config.ConfigManager;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.TakesScreenshot;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;

import java.time.Duration;
import java.util.Optional;

/**
 * Access to the browser for one scenario.
 *
 * <h2>Why the driver is shared and the session is not</h2>
 * PicoContainer builds a fresh {@code BrowserSession} per scenario, but the
 * {@link ChromeDriver} behind it is created once per JVM and reused.
 *
 * <p>That is a deliberate trade, and worth stating because per-scenario drivers are the
 * safer-sounding default. Starting a driver costs roughly twenty seconds on Windows —
 * Selenium Manager resolves a matching chromedriver before Chrome even launches — so a
 * driver per scenario put more than two minutes of pure startup into a suite whose
 * assertions take milliseconds. A suite slow enough that people stop running it before
 * pushing has a worse defect than the isolation risk it avoided.
 *
 * <p>The isolation is bought back explicitly instead. {@link #resetState()} clears
 * cookies and both web storages, then returns the browser to a blank page, so every
 * scenario starts from a known state rather than inheriting whatever the last one left
 * behind.
 *
 * <p>Web storage was originally left alone, on the reasoning that the local dashboard
 * writes none. That reasoning did not survive contact with saucedemo.com, which keeps
 * its cart in {@code localStorage}: the first scenario added a product, and every later
 * one then found a "Remove" button where it expected "Add to cart". The failure looked
 * like a broken selector and was actually shared state — which is the characteristic
 * way this class of bug presents, and the reason the clearing is now unconditional
 * rather than justified per site.
 *
 * <h2>Headless by default</h2>
 * CI has no display, so headless is the default rather than an opt-in someone has to
 * remember. Set {@code SP_API_UI_HEADLESS=false} to watch a run locally, which is worth
 * doing the first time a UI scenario fails for a reason the screenshot does not explain.
 *
 * <h2>No implicit waits</h2>
 * Only a page-load timeout is set. Implicit waits are deliberately left off: mixing them
 * with the explicit waits in {@link com.portfolio.spapi.pages.BasePage} produces
 * timeouts that are neither value and are notoriously hard to reason about. Every
 * element wait in this suite is explicit and states what it is waiting for.
 */
public class BrowserSession {

    private static final Duration PAGE_LOAD_TIMEOUT = Duration.ofSeconds(30);

    static {
        // Selenium warns, twice per driver, that it has no CDP implementation matching
        // the installed Chrome. Nothing here uses DevTools -- the page objects drive the
        // browser through WebDriver alone -- so the warning is noise that buries real
        // output. Silenced rather than pinned to a selenium-devtools-vNNN artifact,
        // which would need bumping on every Chrome major release for no benefit.
        java.util.logging.Logger.getLogger("org.openqa.selenium.devtools")
                .setLevel(java.util.logging.Level.SEVERE);
        java.util.logging.Logger.getLogger("org.openqa.selenium.chromium")
                .setLevel(java.util.logging.Level.SEVERE);
    }

    /** Guarded by {@link #LOCK}. One per JVM; see the class comment. */
    private static WebDriver sharedDriver;

    private static final Object LOCK = new Object();

    /**
     * Whether this scenario actually used the browser.
     *
     * <p>Kept per-session so the {@code @After} hook can tell "the UI scenario ran" from
     * "an unrelated scenario constructed this object and never touched it", and skip
     * screenshotting in the second case.
     */
    private boolean used;

    public WebDriver start() {
        synchronized (LOCK) {
            if (sharedDriver == null) {
                sharedDriver = newDriver();
                // Last resort only. The driver is normally closed by closeShared(),
                // called from an @AfterAll hook; see that method for why a shutdown
                // hook alone is not enough.
                Runtime.getRuntime().addShutdownHook(new Thread(BrowserSession::quitShared));
            }
        }
        used = true;
        resetState();
        return sharedDriver;
    }

    /**
     * Closes the shared driver once the whole run is over.
     *
     * <p>Called from an {@code @AfterAll} hook rather than left to the shutdown hook
     * alone. ChromeDriver keeps non-daemon threads alive, so a JVM that has finished its
     * tests does not actually exit until the driver is quit — Surefire then waits thirty
     * seconds after {@code System.exit(0)}, force-kills the fork, and on Windows leaves
     * the {@code target} directory locked so the next {@code clean} fails. Closing here
     * makes the exit immediate and the shutdown hook a fallback for the case where the
     * run dies before {@code @AfterAll} can run.
     */
    public static void closeShared() {
        quitShared();
    }

    public WebDriver driver() {
        WebDriver current = sharedDriver;
        if (current == null) {
            throw new IllegalStateException(
                    "No browser in scope. Tag the scenario @ui so the hook starts one.");
        }
        used = true;
        return current;
    }

    public boolean isRunning() {
        return used && sharedDriver != null;
    }

    /**
     * Drops what a previous scenario could have left behind.
     *
     * <p>Order matters. Web storage is origin-scoped, so it has to be cleared
     * <em>while the previous page is still loaded</em> — once the driver is on
     * {@code about:blank} there is no origin to clear and the call throws. So: clear
     * storage, then cookies, then navigate away.
     */
    public void resetState() {
        WebDriver current = sharedDriver;
        if (current == null) {
            return;
        }
        try {
            clearWebStorage(current);
            current.manage().deleteAllCookies();
            current.get("about:blank");
        } catch (RuntimeException resetFailed) {
            // A driver that cannot be reset is a driver that cannot be trusted for the
            // next scenario either. Replacing it is cheaper than debugging the leak.
            quitShared();
            synchronized (LOCK) {
                sharedDriver = newDriver();
            }
        }
    }

    /**
     * A PNG of the current viewport, for attaching to a failure report.
     *
     * <p>Returns empty rather than throwing: this runs in an {@code @After} hook while a
     * scenario is already failing, and a screenshot that throws would replace the real
     * assertion failure with a confusing one about the screenshot.
     */
    public Optional<byte[]> screenshot() {
        if (!(sharedDriver instanceof TakesScreenshot camera)) {
            return Optional.empty();
        }
        try {
            return Optional.of(camera.getScreenshotAs(OutputType.BYTES));
        } catch (RuntimeException screenshotFailed) {
            return Optional.empty();
        }
    }

    /** The rendered DOM, which often explains a failure that a screenshot does not. */
    public Optional<String> pageSource() {
        WebDriver current = sharedDriver;
        if (current == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(current.getPageSource());
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    /**
     * Ends this scenario's use of the browser without closing it.
     *
     * <p>The driver outlives the scenario by design; the shutdown hook closes it when the
     * JVM ends. Quitting here would reintroduce the twenty-second restart this class
     * exists to avoid.
     */
    public void release() {
        used = false;
    }

    // ---- Internals --------------------------------------------------------

    /**
     * Empties {@code localStorage} and {@code sessionStorage} for the current origin.
     *
     * <p>Skipped on {@code about:blank} and on a data URL, where there is no origin and
     * the call would throw. Failures are swallowed for the same reason the screenshot
     * helper swallows its own: this runs during setup, and a reset that throws replaces
     * the real failure with a confusing one about the reset.
     */
    private static void clearWebStorage(WebDriver driver) {
        if (!(driver instanceof JavascriptExecutor js)) {
            return;
        }
        String url;
        try {
            url = driver.getCurrentUrl();
        } catch (RuntimeException unavailable) {
            return;
        }
        if (url == null || !url.startsWith("http")) {
            return;
        }
        try {
            js.executeScript("window.localStorage.clear(); window.sessionStorage.clear();");
        } catch (RuntimeException storageUnavailable) {
            // Some pages block storage access. Cookies and the navigation below still
            // run, so the reset degrades rather than failing the scenario.
        }
    }

    private static WebDriver newDriver() {
        ChromeOptions options = new ChromeOptions();

        if (ConfigManager.get().uiHeadless()) {
            options.addArguments("--headless=new");
        }
        options.addArguments(
                "--window-size=1280,900",
                // Required on most CI images, which run as root in a container.
                "--no-sandbox",
                "--disable-dev-shm-usage",
                "--disable-gpu",
                // Nothing here should ever reach the network; failing fast beats a
                // scenario that hangs on a background fetch to an update service.
                "--disable-background-networking",
                "--disable-extensions",
                "--disable-search-engine-choice-screen");

        WebDriver driver = new ChromeDriver(options);
        driver.manage().timeouts().pageLoadTimeout(PAGE_LOAD_TIMEOUT);
        return driver;
    }

    private static void quitShared() {
        synchronized (LOCK) {
            if (sharedDriver != null) {
                try {
                    sharedDriver.quit();
                } catch (RuntimeException alreadyGone) {
                    // Nothing useful to do while the JVM is shutting down.
                } finally {
                    sharedDriver = null;
                }
            }
        }
    }
}
