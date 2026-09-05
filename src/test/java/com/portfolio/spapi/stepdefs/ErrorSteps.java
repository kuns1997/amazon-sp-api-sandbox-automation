package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.context.TestContext;
import com.portfolio.spapi.support.Redact;
import io.cucumber.java.en.Then;
import io.restassured.response.Response;

import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;

/**
 * Assertions on error bodies.
 *
 * <p>Split from {@link ResponseSteps} because the two error contracts this suite
 * meets are genuinely different shapes: LWA speaks RFC 6749
 * ({@code {"error":"invalid_grant"}}) while SP-API speaks its own envelope
 * ({@code {"errors":[{"code":...}]}}). Asserting the specific code, not merely that
 * something failed, is what makes a negative test meaningful — a 400 for the wrong
 * reason is still a bug.
 */
public class ErrorSteps {

    private final TestContext context;

    public ErrorSteps(TestContext context) {
        this.context = context;
    }

    @Then("the OAuth error code is {string}")
    public void theOAuthErrorCodeIs(String expectedCode) {
        Response response = context.lastResponse();
        String actual = response.jsonPath().getString("error");

        assertThat("No 'error' field in the LWA response body: "
                        + Redact.text(response.getBody().asString()),
                actual, notNullValue());
        assertThat("Wrong OAuth error code", actual, equalTo(expectedCode));
    }

    /**
     * Asserts on SP-API's own error envelope, {@code {"errors":[{"code",...}]}}.
     *
     * <p>Reads the whole {@code errors} array rather than {@code errors[0]}: SP-API may
     * report several problems at once, and asserting only on the first would make a
     * scenario pass or fail on the order Amazon happened to list them in.
     */
    @Then("the SP-API error code is {string}")
    public void theSpApiErrorCodeIs(String expectedCode) {
        Response response = context.lastResponse();
        String body = Redact.text(response.getBody().asString());
        List<String> codes = response.jsonPath().getList("errors.code");

        assertThat("No 'errors' array in the SP-API response body: " + body,
                codes, notNullValue());
        assertThat("Expected error code '" + expectedCode + "' among " + codes
                        + ". Body: " + body,
                codes, hasItem(expectedCode));
    }

    /**
     * A rejection has to be actionable.
     *
     * <p>An {@code errors} entry with an empty message is technically in contract and
     * useless in practice — it leaves the caller knowing only that something was wrong
     * with a request they cannot see.
     */
    @Then("the error response explains what went wrong")
    public void theErrorResponseExplainsWhatWentWrong() {
        Response response = context.lastResponse();
        List<String> messages = response.jsonPath().getList("errors.message");

        assertThat("No 'errors' array to read a message from: "
                        + Redact.text(response.getBody().asString()),
                messages, notNullValue());
        assertThat("SP-API returned an error with no message at all",
                messages, not(empty()));
        assertThat("SP-API returned an error whose message is blank, which tells the "
                        + "caller nothing about what to fix",
                messages.stream().anyMatch(m -> m != null && !m.isBlank()), is(true));
    }
}
