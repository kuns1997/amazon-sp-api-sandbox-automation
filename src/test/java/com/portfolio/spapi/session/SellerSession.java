package com.portfolio.spapi.session;

import com.portfolio.spapi.auth.AccessToken;
import com.portfolio.spapi.auth.TokenCache;
import com.portfolio.spapi.context.TestContext;

/**
 * The seller's local session — steps 1, 11, 12 and 13 of the flow.
 *
 * <p>There is deliberately no call to Amazon in {@link #logOut()}. SP-API has no
 * logout or token-revocation endpoint, and inventing one would make the suite test
 * a fiction. Logging out of an OAuth integration means exactly one thing: stop
 * holding the credential. So {@code logOut()} clears the token from the scenario
 * context and from the process-wide cache, and nothing goes over the wire.
 *
 * <p>What makes that assertable is {@link TestContext#clearAccessToken()}: after
 * logout the context reports "send no credential header", so the next request goes
 * out with neither {@code x-amz-access-token} nor {@code Authorization}, and the
 * API's own 401/403 is the proof that the credential is really gone. That is a
 * stronger check than asserting a field is null, because it tests what the client
 * actually puts on the wire.
 */
public class SellerSession {

    private final TestContext context;

    private int loginCount;

    public SellerSession(TestContext context) {
        this.context = context;
    }

    /**
     * Authenticates the seller and stores the resulting token locally.
     * Reuses a cached token when one is still valid.
     */
    public AccessToken logIn() {
        AccessToken token = TokenCache.get(context.lwaClient());
        context.setAccessToken(token);
        loginCount++;
        return token;
    }

    /** Forces a brand-new token from LWA, bypassing the cache. Used by step 13. */
    public AccessToken logInFresh() {
        TokenCache.invalidate();
        return logIn();
    }

    /**
     * Clears the locally held credential. No network call: SP-API has no logout
     * endpoint, and pretending otherwise would be testing something that does not
     * exist.
     */
    public void logOut() {
        context.clearAccessToken();
        TokenCache.invalidate();
    }

    /** True only while a credential is available to send. */
    public boolean isLoggedIn() {
        return context.tokenHeaderValue().isPresent();
    }

    /** How many times this session has authenticated; lets step 13 assert re-login. */
    public int loginCount() {
        return loginCount;
    }
}
