package com.portfolio.spapi.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for secret redaction.
 *
 * <p>Worth testing carefully because the failure is silent and permanent. A redaction
 * bug produces a passing test run whose logs contain a live credential — and once that
 * reaches CI output it must be treated as disclosed, which means rotating the
 * credential, not deleting the log.
 *
 * <p>So each case asserts two things: that the mask appeared, and that the raw secret
 * is genuinely absent from the output. Checking only for the mask would pass a
 * regression that appended the mask while leaving the original in place.
 */
@DisplayName("Redact")
class RedactTest {

    private static final String SECRET = "SUPER-SECRET-VALUE-9876";

    @Nested
    @DisplayName("JSON bodies")
    class JsonBodies {

        @Test
        @DisplayName("masks an LWA token response without destroying the JSON around it")
        void masksLwaTokenResponse() {
            String body = "{\"access_token\":\"Atza|" + SECRET + "\","
                    + "\"refresh_token\":\"Atzr|" + SECRET + "\","
                    + "\"token_type\":\"bearer\",\"expires_in\":3600}";

            String redacted = Redact.text(body);

            assertAll(
                    () -> assertFalse(redacted.contains(SECRET), "The secret survived redaction"),
                    () -> assertTrue(redacted.contains("REDACTED")),
                    () -> assertTrue(redacted.contains("\"expires_in\":3600"),
                            "Non-secret fields must survive, or the log becomes useless"),
                    () -> assertTrue(redacted.contains("\"token_type\":\"bearer\"")));
        }

        @ParameterizedTest(name = "masks the {0} field")
        @ValueSource(strings = {"access_token", "refresh_token", "client_secret", "id_token"})
        void masksEverySensitiveField(String field) {
            String redacted = Redact.text("{\"" + field + "\":\"" + SECRET + "\"}");
            assertFalse(redacted.contains(SECRET), field + " was not redacted");
        }

        @Test
        @DisplayName("is case-insensitive about field names")
        void isCaseInsensitive() {
            assertFalse(Redact.text("{\"Access_Token\":\"" + SECRET + "\"}").contains(SECRET));
        }

        @Test
        @DisplayName("masks every occurrence, not just the first")
        void masksAllOccurrences() {
            String body = "[{\"access_token\":\"" + SECRET + "\"},{\"access_token\":\"" + SECRET + "\"}]";
            assertFalse(Redact.text(body).contains(SECRET));
        }
    }

    @Nested
    @DisplayName("form bodies and headers")
    class FormsAndHeaders {

        @Test
        @DisplayName("masks credentials in an urlencoded token request")
        void masksFormEncodedCredentials() {
            String form = "grant_type=refresh_token&refresh_token=" + SECRET
                    + "&client_id=amzn1.app&client_secret=" + SECRET;

            String redacted = Redact.text(form);

            assertAll(
                    () -> assertFalse(redacted.contains(SECRET)),
                    () -> assertTrue(redacted.contains("grant_type=refresh_token"),
                            "grant_type is not a secret and is needed to diagnose failures"));
        }

        @Test
        @DisplayName("masks the SP-API credential header")
        void masksAccessTokenHeader() {
            String headers = "Accept: application/json\n"
                    + "x-amz-access-token: Atza|" + SECRET + "\n"
                    + "x-amzn-RequestId: abc-123";

            String redacted = Redact.text(headers);

            assertAll(
                    () -> assertFalse(redacted.contains(SECRET)),
                    () -> assertTrue(redacted.contains("x-amzn-RequestId: abc-123"),
                            "The request id is the one thing worth quoting to Amazon support"));
        }

        @Test
        @DisplayName("masks an Authorization header")
        void masksAuthorizationHeader() {
            assertFalse(Redact.text("Authorization: Bearer " + SECRET).contains(SECRET));
        }
    }

    @Nested
    @DisplayName("fingerprinting a single value")
    class Fingerprints {

        @Test
        @DisplayName("shows a short prefix and the length, never the whole value")
        void fingerprintRevealsOnlyAPrefix() {
            String fingerprint = Redact.value("abcdefghijklmnop");

            assertAll(
                    () -> assertTrue(fingerprint.startsWith("abcd"), "a prefix aids debugging"),
                    () -> assertFalse(fingerprint.contains("efghijklmnop"), "the tail must stay hidden"),
                    () -> assertTrue(fingerprint.contains("len=16")));
        }

        /**
         * A quarter of a short secret is still too much, so the prefix must vanish
         * entirely rather than shrink proportionally.
         */
        @Test
        @DisplayName("reveals nothing at all for a short value")
        void shortValuesRevealNothing() {
            String fingerprint = Redact.value("abc");
            assertAll(
                    () -> assertFalse(fingerprint.startsWith("a")),
                    () -> assertTrue(fingerprint.contains("REDACTED")),
                    () -> assertTrue(fingerprint.contains("len=3")));
        }

        @Test
        @DisplayName("distinguishes null from blank, so a misconfiguration is diagnosable")
        void nullAndBlankAreDistinct() {
            assertAll(
                    () -> assertEquals("<null>", Redact.value(null)),
                    () -> assertEquals("<blank>", Redact.value("   ")));
        }

        @Test
        @DisplayName("two different secrets fingerprint differently")
        void differentSecretsLookDifferent() {
            assertFalse(Redact.value("aaaaaaaaaaaaaaaa").equals(Redact.value("bbbbbbbbbbbbbbbb")));
        }
    }

    @Nested
    @DisplayName("inputs that must not throw")
    class Robustness {

        /** Redaction runs inside failure handlers, where a second exception hides the first. */
        @ParameterizedTest
        @NullAndEmptySource
        void nullAndEmptyPassThrough(String raw) {
            assertEquals(raw, Redact.text(raw));
        }

        @Test
        @DisplayName("leaves text with no secrets untouched")
        void plainTextIsUnchanged() {
            String plain = "{\"errors\":[{\"code\":\"InvalidInput\",\"message\":\"Bad request\"}]}";
            assertEquals(plain, Redact.text(plain));
        }

        @Test
        @DisplayName("handles a non-JSON error page")
        void handlesHtml() {
            String html = "<html><body>503 Service Unavailable</body></html>";
            assertEquals(html, Redact.text(html));
        }
    }
}
