package com.portfolio.spapi.wiremock;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

/**
 * Owns the lifetime of a local WireMock server, one per scenario.
 *
 * <p>Why a stub at all, in a suite whose whole point is the real sandbox: the SP-API
 * sandbox cannot be made to return 429, or to fail twice and then succeed, or to
 * hang past a read timeout. Those are exactly the behaviours steps 7 to 9 of the
 * seller flow are about. Asserting them against the sandbox would mean waiting for
 * a throttle that may never come, which is a flaky test dressed up as an integration
 * test.
 *
 * <p>So the split is deliberate and tagged: {@code @sandbox} scenarios prove the
 * request and response contract against Amazon, and {@code @wiremock} scenarios prove
 * the client's reaction to failure. Neither pretends to be the other, and a sandbox
 * outage cannot mask a regression in the retry logic.
 *
 * <p>A fresh server on an OS-assigned port per scenario keeps scenarios independent
 * and lets them run in parallel without fighting over a fixed port.
 */
public class WireMockLifecycle {

    private WireMockServer server;

    /** Starts a server on a free port and returns its base URL. */
    public String start() {
        if (server != null && server.isRunning()) {
            return baseUrl();
        }
        server = new WireMockServer(WireMockConfiguration.options()
                .dynamicPort()
                // Keep CI logs quiet; failures are diagnosed from the request journal.
                .notifier(new com.github.tomakehurst.wiremock.common.Slf4jNotifier(false)));
        server.start();
        return baseUrl();
    }

    public void stop() {
        if (server != null) {
            if (server.isRunning()) {
                server.stop();
            }
            server = null;
        }
    }

    public boolean isRunning() {
        return server != null && server.isRunning();
    }

    public WireMockServer server() {
        if (server == null || !server.isRunning()) {
            throw new IllegalStateException(
                    "WireMock is not running. Tag the scenario @wiremock so the hook starts it.");
        }
        return server;
    }

    public int port() {
        return server().port();
    }

    /** Loopback base URL. {@code ConfigManager} allows loopback precisely for this. */
    public String baseUrl() {
        return "http://localhost:" + server().port();
    }
}
