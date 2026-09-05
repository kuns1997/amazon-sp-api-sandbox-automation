package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.context.TestContext;
import com.portfolio.spapi.support.Redact;
import com.portfolio.spapi.support.SchemaValidator;
import io.cucumber.java.en.Then;
import io.restassured.response.Response;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;

/**
 * Assertions that apply to any response, whatever endpoint produced it.
 *
 * <p>Deliberately endpoint-agnostic and kept in its own class so that every later
 * feature — catalog, inventory, orders, rate limits — reuses these two steps rather
 * than restating "the response status code is 200" per area. The response itself is
 * read from {@link TestContext}, which every client records into.
 */
public class ResponseSteps {

    private final TestContext context;

    public ResponseSteps(TestContext context) {
        this.context = context;
    }

    /**
     * Asserts the exact status code, never a 2xx/4xx family.
     *
     * <p>A 400 silently becoming a 422 is a contract break that a consumer's error
     * handling can depend on, so "any 4xx" would pass through exactly the regression
     * this suite exists to catch.
     */
    @Then("the response status code is {int}")
    public void theResponseStatusCodeIs(int expected) {
        Response response = context.lastResponse();
        assertThat(
                "Unexpected status for '" + context.scenarioName() + "'."
                        + System.lineSeparator() + "  body: " + Redact.text(response.getBody().asString()),
                response.statusCode(), equalTo(expected));
    }

    @Then("the response matches the {string} schema")
    public void theResponseMatchesTheSchema(String schemaFileName) {
        SchemaValidator.assertMatches(context.lastResponse(), schemaFileName);
    }
}
