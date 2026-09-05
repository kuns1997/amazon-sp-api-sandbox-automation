package com.portfolio.spapi.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * Shared Jackson access.
 *
 * <p>One configured {@link ObjectMapper} for the whole suite. Creating mappers ad
 * hoc is both slow and a source of drift, where two call sites disagree about how
 * to treat an unknown field.
 */
public final class Json {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            // Amazon adds fields over time; an unknown field is not a test failure.
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private Json() {
    }

    public static ObjectMapper mapper() {
        return MAPPER;
    }

    public static JsonNode parse(String raw) {
        try {
            return MAPPER.readTree(raw == null ? "" : raw);
        } catch (JsonProcessingException e) {
            throw new AssertionError(
                    "Expected a JSON body but could not parse it: " + e.getOriginalMessage()
                            + System.lineSeparator() + "Body was: " + Redact.text(raw), e);
        }
    }

    /** Pretty-prints for report attachments, with secrets masked. */
    public static String pretty(String raw) {
        if (raw == null || raw.isBlank()) {
            return "<empty body>";
        }
        try {
            return Redact.text(MAPPER.writeValueAsString(MAPPER.readTree(raw)));
        } catch (JsonProcessingException e) {
            // Not JSON (an HTML error page, say). Show it as-is rather than hiding it.
            return Redact.text(raw);
        }
    }

    public static String write(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialise " + value.getClass(), e);
        }
    }
}
