package com.portfolio.spapi.ui;

import com.portfolio.spapi.support.Fixtures;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Serves the Seller Dashboard and the handful of endpoints it reads, on one loopback
 * port, for the lifetime of a scenario.
 *
 * <h2>Why a local UI at all</h2>
 * SP-API is a REST API with no user interface of its own, and Seller Central cannot be
 * driven by a test: it is behind a login wall with bot detection, and automating it
 * would be against Amazon's terms. The honest options were therefore to skip browser
 * coverage entirely, or to build a small operator console over the sandbox contract and
 * drive that. This is the second.
 *
 * <p>It is scaffolding, and calling it that matters. What it demonstrates is real — a
 * page object model, waits that are not sleeps, screenshot-on-failure evidence, and a
 * rendering layer asserted against the *same committed fixtures* the API scenarios use,
 * so a contract change breaks both together. What it is not is a test of anything
 * Amazon ships.
 *
 * <h2>Why same origin</h2>
 * The page and its data come from one server, so there is no CORS preflight to
 * configure and no second port to coordinate. That removes a whole category of setup
 * failure that looks, from a red test, exactly like a product bug.
 */
public class LocalUiServer {

    private static final String JSON = "application/json; charset=utf-8";
    private static final String HTML = "text/html; charset=utf-8";

    /** Matches the envelope SP-API returns when it throttles. */
    private static final String THROTTLED_BODY =
            "{\"errors\":[{\"code\":\"QuotaExceeded\","
                    + "\"message\":\"You exceeded your quota for the requested resource.\","
                    + "\"details\":\"\"}]}";

    private HttpServer server;

    /**
     * The server's request threads, held so they can actually be shut down.
     *
     * <p>{@link HttpServer#stop} does not touch an executor the caller supplied, so
     * without this the pool's non-daemon threads outlive the tests and the JVM never
     * exits — Surefire waits thirty seconds and then force-kills the fork, which also
     * leaves the {@code target} directory locked on Windows.
     */
    private ExecutorService requestThreads;

    /** When true, the orders endpoint serves a well formed but empty page. */
    private volatile boolean ordersEmpty;

    /** Starts on an OS-assigned port and returns the dashboard's base URL. */
    public String start() {
        if (server != null) {
            return baseUrl();
        }
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not start the local dashboard server", e);
        }

        server.createContext("/", this::serveDashboard);
        server.createContext("/orders/v0/orders", this::serveOrders);
        server.createContext("/fba/inventory/v1/summaries", this::serveInventory);

        // A small pool rather than the default single caller thread: the page issues
        // its fetch while the browser is still loading assets, and a serialised
        // executor turns that overlap into a hang that reads like a flaky test.
        //
        // Daemon threads as well as an explicit shutdown, deliberately belt and braces:
        // the shutdown is the correct fix, and the daemon flag means a future early
        // return that skips stop() degrades to a leaked thread rather than a build that
        // hangs for thirty seconds and gets killed.
        requestThreads = Executors.newFixedThreadPool(4, runnable -> {
            Thread thread = new Thread(runnable, "local-ui-server");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(requestThreads);
        server.start();
        return baseUrl();
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (requestThreads != null) {
            requestThreads.shutdownNow();
            requestThreads = null;
        }
        ordersEmpty = false;
    }

    public boolean isRunning() {
        return server != null;
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + requireServer().getAddress().getPort();
    }

    public String dashboardUrl() {
        return baseUrl() + "/dashboard";
    }

    /** Makes the next orders load return a page with no orders on it. */
    public void serveEmptyOrders() {
        this.ordersEmpty = true;
    }

    // ---- Handlers ---------------------------------------------------------

    private void serveDashboard(HttpExchange exchange) throws IOException {
        respond(exchange, 200, HTML, readClasspath("ui/dashboard.html"));
    }

    /**
     * Serves the orders page, or a throttling error when the page asks for one.
     *
     * <p>The {@code fail} parameter exists so the dashboard's own error handling is
     * testable. A UI that renders an error banner only in code nobody exercises is a UI
     * whose worst-day behaviour is unknown.
     */
    private void serveOrders(HttpExchange exchange) throws IOException {
        Map<String, String> query = queryParams(exchange);

        if ("429".equals(query.get("fail"))) {
            respond(exchange, 429, JSON, THROTTLED_BODY);
            return;
        }
        String fixture = ordersEmpty ? "orders-empty-page.json" : "orders-final-page.json";
        respond(exchange, 200, JSON, Fixtures.load(fixture));
    }

    private void serveInventory(HttpExchange exchange) throws IOException {
        respond(exchange, 200, JSON, Fixtures.load("inventory-summaries.json"));
    }

    // ---- Plumbing ---------------------------------------------------------

    private static Map<String, String> queryParams(HttpExchange exchange) {
        String raw = exchange.getRequestURI().getQuery();
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }
        return java.util.Arrays.stream(raw.split("&"))
                .map(pair -> pair.split("=", 2))
                .filter(parts -> parts.length == 2)
                .collect(java.util.stream.Collectors.toMap(
                        parts -> parts[0], parts -> parts[1], (first, second) -> first));
    }

    private static void respond(HttpExchange exchange, int status, String contentType, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        try (var out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static String readClasspath(String path) {
        try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("No resource on the classpath at '" + path + "'");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read '" + path + "'", e);
        }
    }

    private HttpServer requireServer() {
        if (server == null) {
            throw new IllegalStateException(
                    "The dashboard server is not running. Tag the scenario @ui so the hook starts it.");
        }
        return server;
    }
}
