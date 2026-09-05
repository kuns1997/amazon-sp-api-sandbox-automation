package com.portfolio.spapi.ui;

import com.portfolio.spapi.config.ConfigManager;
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
 * <p>The isolation is bought back explicitly instead. {@link #resetState()} deletes
 * cookies and returns the browser to a blank page, and every scenario navigates to the
 * dashboard fresh rather than inheriting whatever the last one left on screen.
 *
 * <p>What that does <em>not</em> clear is {@code localStorage} and
 * {@code sessionStorage}, and the omission is deliberate rather than overlooked: the
 * dashboard writes neither, and clearing them would mean navigating to the origin
 * first — which is exactly the state this method exists to leave behind. The moment the
 * dashboard grows a login, a server-side session or any persisted client state, sharing
 * the driver stops being safe and this decision has to be revisited rather than patched
 * around with more clearing.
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
     * <p>Deletes cookies and parks the browser on {@code about:blank}, so the next
     * scenario starts from a known screen rather than the last one's final state. See
     * the class comment for what this deliberately does not clear.
     */
    public void resetState() {
        WebDriver current = sharedDriver;
        if (current == null) {
            return;
        }
        try {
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
