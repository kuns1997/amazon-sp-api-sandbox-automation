package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.auth.AccessToken;
import com.portfolio.spapi.auth.LwaClient;
import com.portfolio.spapi.auth.LwaCredentials;
import com.portfolio.spapi.auth.TokenCache;
import com.portfolio.spapi.context.TestContext;
import com.portfolio.spapi.session.SellerSession;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;

import java.time.Duration;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;

/**
 * Login with Amazon steps: obtaining a token, reusing it, rotating it, and every way
 * the exchange can legitimately fail.
 *
 * <p>Two distinct routes into LWA are used deliberately, and the difference is the
 * point rather than an inconsistency:
 *
 * <ul>
 *   <li>{@link SellerSession} for the lifecycle scenarios, because it goes through
 *       {@link TokenCache} and so is what makes "was LWA actually called?" assertable;</li>
 *   <li>{@link LwaClient#requestToken(Map)} directly for the contract scenarios,
 *       because it returns the raw response, letting the same scenario assert a status
 *       code, a JSON schema <em>and</em> an OAuth error code on one exchange.</li>
 * </ul>
 *
 * <p>A previous token value is stashed in the context rather than in a field: fields on
 * a step class survive only as long as the scenario, but stashing it makes the handoff
 * between the "remember" and "compare" steps explicit and self-documenting.
 */
public class AuthSteps {

    /** Context key for the token captured before a re-authentication. */
    private static final String PREVIOUS_TOKEN = "auth.previousTokenValue";

    private static final String GRANT_TYPE = "grant_type";

    private final TestContext context;
    private final SellerSession session;

    public AuthSteps(TestContext context, SellerSession session) {
        this.context = context;
        this.session = session;
    }

    // ---- Given ------------------------------------------------------------

    /**
     * Documents the precondition the {@code @sandbox} hook already enforces.
     *
     * <p>Kept as a real assertion rather than a no-op: if the hook's tag expression is
     * ever changed, this fails with a clear message instead of firing a request at LWA
     * with placeholder credentials and reporting a confusing 401.
     */
    @Given("the seller has SP-API sandbox credentials configured")
    public void theSellerHasSandboxCredentialsConfigured() {
        assertThat(context.config().missingCredentialsMessage(),
                context.config().hasLiveCredentials(), is(true));
    }

    @Given("the seller is authenticated with LWA")
    public void theSellerIsAuthenticatedWithLwa() {
        session.logIn();
    }

    // ---- When: lifecycle --------------------------------------------------

    /**
     * The raw token exchange, recorded so status and schema can both be asserted.
     * Goes straight to LWA rather than through the cache, because a scenario asserting
     * on the response body needs a response body.
     */
    @When("the seller requests an access token from LWA")
    public void theSellerRequestsAnAccessTokenFromLwa() {
        LwaClient lwa = context.lwaClient();
        Response response = lwa.requestToken(lwa.refreshTokenForm());
        context.setLastResponse(response);
        if (response.statusCode() == 200) {
            context.setAccessToken(lwa.parseToken(response));
        }
    }

    @When("the seller authenticates with LWA")
    public void theSellerAuthenticatesWithLwa() {
        session.logIn();
    }

    @When("the seller authenticates again without using the cached token")
    public void theSellerAuthenticatesAgainWithoutTheCachedToken() {
        session.logInFresh();
    }

    @When("the seller remembers the current access token")
    public void theSellerRemembersTheCurrentAccessToken() {
        context.put(PREVIOUS_TOKEN, context.requireAccessToken().value());
    }

    @When("the seller requests a grantless token for the notifications scope")
    public void theSellerRequestsAGrantlessToken() {
        String scope = context.config().scope();
        context.setAccessToken(context.lwaClient().fetchGrantlessToken(scope));
    }

    /**
     * Authenticates while tolerating failure, so the scenario can assert on <em>how</em>
     * it failed. Letting the exception propagate would abort the scenario before any
     * Then step ran, which would prove only that something went wrong.
     */
    @When("the seller attempts to authenticate with LWA")
    public void theSellerAttemptsToAuthenticateWithLwa() {
        try {
            session.logIn();
        } catch (RuntimeException expected) {
            context.setLastError(expected);
            if (expected instanceof LwaClient.LwaException lwaFailure && lwaFailure.response() != null) {
                context.setLastResponse(lwaFailure.response());
            }
        }
    }

    // ---- When: negative token exchanges ----------------------------------

    @When("the seller requests an LWA token with an invalid client secret")
    public void theSellerRequestsATokenWithAnInvalidClientSecret() {
        LwaClient lwa = context.lwaClient();
        LwaCredentials broken = lwa.credentials()
                .withClientSecret("INVALID-CLIENT-SECRET-FOR-NEGATIVE-TEST");
        context.setLastResponse(lwa.requestToken(lwa.refreshTokenForm(broken)));
    }

    @When("the seller requests an LWA token with an invalid refresh token")
    public void theSellerRequestsATokenWithAnInvalidRefreshToken() {
        LwaClient lwa = context.lwaClient();
        LwaCredentials broken = lwa.credentials()
                .withRefreshToken("Atzr|INVALID-REFRESH-TOKEN-FOR-NEGATIVE-TEST");
        context.setLastResponse(lwa.requestToken(lwa.refreshTokenForm(broken)));
    }

    @When("the seller requests an LWA token with grant type {string}")
    public void theSellerRequestsATokenWithGrantType(String grantType) {
        LwaClient lwa = context.lwaClient();
        Map<String, String> form = lwa.refreshTokenForm();
        form.put(GRANT_TYPE, grantType);
        context.setLastResponse(lwa.requestToken(form));
    }

    @When("the seller requests an LWA token with no grant type")
    public void theSellerRequestsATokenWithNoGrantType() {
        LwaClient lwa = context.lwaClient();
        Map<String, String> form = lwa.refreshTokenForm();
        form.remove(GRANT_TYPE);
        context.setLastResponse(lwa.requestToken(form));
    }

    // ---- Then: token state ------------------------------------------------

    @Then("the seller holds a usable access token")
    public void theSellerHoldsAUsableAccessToken() {
        AccessToken token = context.requireAccessToken();

        assertThat("Access token value must not be blank", token.value().isBlank(), is(false));
        assertThat("A usable token must not already be expired: " + token,
                token.isExpired(), is(false));
        assertThat("The token must be what actually goes on the wire",
                context.tokenHeaderValue().orElse(null), equalTo(token.value()));
    }

    @Then("the access token has not expired")
    public void theAccessTokenHasNotExpired() {
        AccessToken token = context.requireAccessToken();
        assertThat("Token has already expired: " + token, token.isExpired(), is(false));
        assertThat("Token should have lifetime remaining: " + token,
                token.remainingLifetime().toSeconds(), greaterThan(0L));
    }

    /**
     * Upper bound on token lifetime.
     *
     * <p>A short-lived credential is a security property, not a detail: if LWA ever
     * started issuing long-lived tokens, every consumer's exposure window would widen
     * silently. This asserts the contract rather than trusting it.
     */
    @Then("the access token expires within the next {int} seconds")
    public void theAccessTokenExpiresWithin(int seconds) {
        AccessToken token = context.requireAccessToken();
        assertThat("Token lifetime exceeds the documented " + seconds + "s maximum: " + token,
                token.expiresWithin(Duration.ofSeconds(seconds)), is(true));
    }

    @Then("the seller holds a different access token than before")
    public void theSellerHoldsADifferentAccessToken() {
        String previous = context.get(PREVIOUS_TOKEN, String.class);
        String current = context.requireAccessToken().value();

        assertThat("Re-authentication returned the same token value, so the cache was "
                        + "not actually bypassed", current, not(equalTo(previous)));
    }

    @Then("no access token is held locally")
    public void noAccessTokenIsHeldLocally() {
        assertThat("A token is still held after a failed or refused exchange",
                context.accessToken().isPresent(), is(false));
        assertThat("No credential header should be sent when no token is held",
                context.tokenHeaderValue().isPresent(), is(false));
    }

    // ---- Then: LWA call accounting ---------------------------------------

    @Then("LWA was called {int} time")
    public void lwaWasCalledOnce(int expected) {
        assertLwaCallCount(expected);
    }

    @Then("LWA was called {int} times")
    public void lwaWasCalledTimes(int expected) {
        assertLwaCallCount(expected);
    }

    // ---- Then: failure quality -------------------------------------------

    /**
     * A failed authentication must say what went wrong and must not say it with a
     * credential in it.
     *
     * <p>Both halves matter. A null-token-and-no-message failure sends the next
     * engineer hunting through logs; a helpfully verbose one that echoes the refresh
     * token puts a live credential into CI output, where it is far harder to retract
     * than to prevent.
     */
    @Then("authentication failed with a clear message")
    public void authenticationFailedWithAClearMessage() {
        Throwable error = context.requireLastError();
        String message = String.valueOf(error.getMessage());

        assertThat("Authentication failed without an explanatory message: " + error,
                message.isBlank(), is(false));
        assertThat("Failure message is too terse to diagnose from: '" + message + "'",
                message.length(), greaterThan(20));

        LwaCredentials credentials = context.lwaClient().credentials();
        assertThat("Failure message leaks the client secret",
                message.contains(credentials.clientSecret()), is(false));
        assertThat("Failure message leaks the refresh token",
                message.contains(credentials.refreshToken()), is(false));
    }

    // ---- Internals --------------------------------------------------------

    private void assertLwaCallCount(int expected) {
        assertThat("Wrong number of calls to the LWA token endpoint. LWA is itself rate "
                        + "limited, so an extra call is a real defect and a missing one means "
                        + "a stale token was served.",
                TokenCache.fetchCount(), equalTo(expected));
    }
}
