package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.auth.AccessToken;
import com.portfolio.spapi.auth.LwaClient;
import com.portfolio.spapi.auth.LwaCredentials;
import com.portfolio.spapi.config.ConfigManager;
import com.portfolio.spapi.context.TestContext;
import com.portfolio.spapi.session.SellerSession;
import com.portfolio.spapi.wiremock.SpApiStubs;
import com.portfolio.spapi.wiremock.WireMockLifecycle;
import io.cucumber.java.en.Given;

/**
 * Steps that stand a fake LWA token endpoint up in front of the client.
 *
 * <p>These are what let token handling be proven on a machine with no Amazon
 * credentials — a fresh clone, or a pull request from a fork where secrets are
 * deliberately unavailable. That is not a convenience: a suite that can only run for
 * people holding credentials is a suite most contributors cannot run at all, and one
 * whose failures are indistinguishable from a misconfigured {@code .env}.
 *
 * <p>Every stub here is paired with {@link LwaCredentials#stub()}, so the values on the
 * wire are obviously fake and travel no further than loopback.
 */
public class LwaStubSteps {

    private final TestContext context;
    private final WireMockLifecycle wireMock;
    private final SellerSession session;

    public LwaStubSteps(TestContext context, WireMockLifecycle wireMock, SellerSession session) {
        this.context = context;
        this.wireMock = wireMock;
        this.session = session;
    }

    @Given("LWA is stubbed to issue a token that expires in {int} seconds")
    public void lwaIsStubbedToIssueAToken(int expiresInSeconds) {
        SpApiStubs.lwaTokenSucceeds(wireMock.server(), expiresInSeconds);
        useStubbedLwa();
    }

    @Given("LWA is stubbed to rotate access tokens on every call")
    public void lwaIsStubbedToRotateTokens() {
        SpApiStubs.lwaTokenRotates(wireMock.server(), 3600);
        useStubbedLwa();
    }

    @Given("LWA is stubbed to be unavailable")
    public void lwaIsStubbedToBeUnavailable() {
        SpApiStubs.lwaUnavailable(wireMock.server());
        useStubbedLwa();
    }

    @Given("LWA is stubbed to return a success body with no access token")
    public void lwaIsStubbedToReturnNoAccessToken() {
        SpApiStubs.lwaTokenSucceedsWithoutToken(wireMock.server());
        useStubbedLwa();
    }

    @Given("LWA is stubbed to reject the grant with status {int} and error {string}")
    public void lwaIsStubbedToRejectTheGrant(int status, String errorCode) {
        SpApiStubs.lwaTokenFails(wireMock.server(), status, errorCode);
        useStubbedLwa();
    }

    @Given("the seller is authenticated against the stubbed LWA endpoint")
    public void theSellerIsAuthenticatedAgainstTheStub() {
        session.logIn();
    }

    /**
     * Puts an obviously-fake but structurally valid token straight into the context.
     *
     * <p>For scenarios whose subject is an SP-API endpoint rather than authentication
     * itself. Stubbing LWA as well would mean two stubs and an extra round trip to set
     * up a precondition none of those scenarios assert on — and it would make a
     * pagination failure look, at a glance, like an auth failure.
     *
     * <p>The token still goes through {@link TestContext#setAccessToken}, so the client
     * sends a real {@code x-amz-access-token} header and the credential-enforcement
     * stubs behave exactly as they would against a live token.
     */
    @Given("the seller holds a stubbed access token")
    public void theSellerHoldsAStubbedAccessToken() {
        context.setAccessToken(AccessToken.issuedNow(
                "Atza|STUB-NOT-A-REAL-ACCESS-TOKEN", "bearer", 3600L));
    }

    /**
     * Repoints the scenario's LWA client at the local stub.
     *
     * <p>Set on the context rather than on a config value or a system property, so the
     * redirection dies with the scenario. A global override would leak into whatever
     * ran next and could, in the worst case, send a later scenario's real credentials
     * to a stub or its stub traffic to Amazon.
     */
    private void useStubbedLwa() {
        String stubTokenUrl = wireMock.baseUrl() + SpApiStubs.LWA_TOKEN_PATH;
        context.useLwaClient(new LwaClient(
                ConfigManager.get(), stubTokenUrl, LwaCredentials.stub()));
    }
}
