package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.context.TestContext;
import com.portfolio.spapi.support.Redact;
import io.cucumber.java.en.Then;
import io.restassured.response.Response;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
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
}
