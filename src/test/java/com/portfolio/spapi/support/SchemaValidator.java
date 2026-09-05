package com.portfolio.spapi.support;

import io.restassured.module.jsv.JsonSchemaValidator;
import io.restassured.response.Response;
import org.hamcrest.Matcher;

/**
 * JSON Schema assertions against response bodies.
 *
 * <p>Schema validation is the difference between "the endpoint returned 200" and
 * "the endpoint returned the contract we integrated against". A field silently
 * changing type from number to string is exactly the kind of break that passes a
 * status-code assertion and then fails in production.
 *
 * <p>Schemas live in {@code src/test/resources/schemas/}.
 */
public final class SchemaValidator {

    private static final String SCHEMA_ROOT = "schemas/";

    private SchemaValidator() {
    }

    /** Hamcrest matcher for a schema file, for use inside a fluent chain. */
    public static Matcher<?> matches(String schemaFileName) {
        return JsonSchemaValidator.matchesJsonSchemaInClasspath(SCHEMA_ROOT + schemaFileName);
    }

    /**
     * Asserts the response body satisfies the named schema.
     *
     * <p>The default failure message from the validator lists the schema violations
     * but not which response produced them, which is unhelpful when several
     * scenarios share a schema. The status code and Amazon request id are added
     * here so a CI failure can be traced back to a specific call.
     */
    public static void assertMatches(Response response, String schemaFileName) {
        try {
            response.then().assertThat().body(matches(schemaFileName));
        } catch (AssertionError failure) {
            throw new AssertionError(
                    "Response did not match schema '" + schemaFileName + "'."
                            + System.lineSeparator() + describe(response)
                            + System.lineSeparator() + failure.getMessage(),
                    failure);
        }
    }

    private static String describe(Response response) {
        String requestId = response.getHeader("x-amzn-RequestId");
        return "  status    : " + response.statusCode() + System.lineSeparator()
                + "  requestId : " + (requestId == null ? "<none>" : requestId) + System.lineSeparator()
                + "  body      : " + Redact.text(response.getBody().asString());
    }
}
