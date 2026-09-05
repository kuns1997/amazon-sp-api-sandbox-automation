package com.portfolio.spapi.support;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * Loads canned response bodies from {@code src/test/resources/fixtures/}.
 *
 * <p>Stub bodies live in files rather than in string literals so they can be
 * validated against the same JSON Schemas the live responses are checked against.
 * A fixture that no longer matches the schema is a stub that has drifted from the
 * real contract, and the schema tests catch it.
 */
public final class Fixtures {

    private static final String ROOT = "fixtures/";

    private Fixtures() {
    }

    public static String load(String fileName) {
        String path = ROOT + fileName;
        try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalArgumentException("No fixture on the classpath at '" + path + "'");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read fixture '" + path + "'", e);
        }
    }
}
