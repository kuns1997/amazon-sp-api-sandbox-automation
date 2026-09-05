package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.context.TestContext;
import com.portfolio.spapi.ratelimit.RateLimitHeader;
import io.cucumber.java.en.Then;
import io.restassured.response.Response;

import java.time.Duration;
import java.util.Optional;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;

/**
 * Throttling steps: what SP-API says when it refuses, and what the client reads from it.
 *
 * <p>The header assertions are deliberately tolerant in one direction and strict in the
 * other. Amazon documents {@code x-amzn-RateLimit-Limit} as informational and explicitly
 * not guaranteed on every response, so requiring it on a live sandbox call would produce
 * failures that are not defects. But when it <em>is</em> present it must parse as a
 * positive rate — a header the client cannot read is worse than one that is absent,
 * because absent is handled and unparseable usually is not.
 *
 * <p>{@code Retry-After} is the opposite case, and is asserted strictly on the stubbed
 * 429s: when the server says how long to wait, honouring it beats any backoff formula,
 * because the formula is guessing and the server is not.
 */
public class RateLimitSteps {

    private final TestContext context;

    public RateLimitSteps(TestContext context) {
        this.context = context;
    }

    // ---- Then: the throttling verdict -------------------------------------
    //
    // There is no When step here on purpose. Throttling is a property of a response,
    // not a distinct kind of request, so these scenarios reuse the ordinary
    // "requests the first page of orders" step from OrdersSteps. A parallel
    // "makes a throttled request" step would read as though the client asked to be
    // throttled, and would be one more phrasing to keep in step with the client.

    @Then("the response is classified as throttled")
    public void theResponseIsClassifiedAsThrottled() {
        Response response = context.lastResponse();

        assertThat("Status " + response.statusCode() + " was not classified as throttling. "
                        + "Only 429 means 'slow down'; treating a 400 or a 503 as throttling "
                        + "would make the client retry a request that will never succeed.",
                RateLimitHeader.isThrottled(response), is(true));
    }

    @Then("the response is not classified as throttled")
    public void theResponseIsNotClassifiedAsThrottled() {
        Response response = context.lastResponse();

        assertThat("A " + response.statusCode() + " was classified as throttling, which "
                        + "would send the client into a pointless retry loop",
                RateLimitHeader.isThrottled(response), is(false));
    }

    // ---- Then: header parsing ---------------------------------------------

    @Then("the advertised rate limit is a positive number of requests per second")
    public void theAdvertisedRateLimitIsPositive() {
        Response response = context.lastResponse();
        String raw = response.getHeader(RateLimitHeader.RATE_LIMIT);

        assertThat("The response carried no " + RateLimitHeader.RATE_LIMIT + " header at "
                        + "all, so there is nothing to parse.", raw, notNullValue());

        Optional<Double> parsed = RateLimitHeader.rateLimit(response);
        assertThat("The rate limit header was present as '" + raw + "' but could not be "
                        + "parsed. An unreadable header is worse than a missing one: the "
                        + "missing case is handled, this one usually is not.",
                parsed.isPresent(), is(true));
        assertThat("Rate limit advertised as " + parsed.orElseThrow()
                        + " requests/second, which would permit no traffic at all",
                parsed.orElseThrow(), greaterThan(0.0));
    }

    /**
     * A rate limit header, when present, must be readable — but its absence is legal.
     *
     * <p>Written as one step rather than two so that a live sandbox response can be
     * asserted without the scenario becoming order- or luck-dependent on whether Amazon
     * chose to include the header on that particular call.
     */
    @Then("any advertised rate limit is readable")
    public void anyAdvertisedRateLimitIsReadable() {
        Response response = context.lastResponse();
        String raw = response.getHeader(RateLimitHeader.RATE_LIMIT);

        if (raw == null || raw.isBlank()) {
            return;
        }
        assertThat("The " + RateLimitHeader.RATE_LIMIT + " header was present as '" + raw
                        + "' but did not parse as a number",
                RateLimitHeader.rateLimit(response).isPresent(), is(true));
    }

    @Then("the response asks the client to wait {int} seconds")
    public void theResponseAsksTheClientToWait(int expectedSeconds) {
        Response response = context.lastResponse();
        Optional<Duration> retryAfter = RateLimitHeader.retryAfter(response);

        assertThat("A 429 arrived with no readable Retry-After header. Without it the "
                        + "client has to guess how long to wait, and guessing wrong is what "
                        + "turns throttling into an outage.",
                retryAfter.isPresent(), is(true));
        assertThat("Wrong Retry-After duration",
                retryAfter.orElseThrow().toSeconds(), equalTo((long) expectedSeconds));
    }

    @Then("the response carries an Amazon request id")
    public void theResponseCarriesARequestId() {
        Response response = context.lastResponse();

        assertThat("No " + RateLimitHeader.REQUEST_ID + " on the response. It is the only "
                        + "identifier Amazon support can act on, so a failure without one is "
                        + "far harder to escalate.",
                RateLimitHeader.requestId(response).isPresent(), is(true));
    }
}
