package com.portfolio.spapi.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for the sandbox-only guard and config resolution.
 *
 * <p>The guard is the single most important safety property in this repository. It is
 * what stands between a mistyped environment variable and a test suite reading real
 * seller data or placing real orders against production Amazon. A test proving it
 * rejects production hostnames is not ceremony — it is the thing that makes the
 * README's "sandbox only" claim verifiable rather than aspirational.
 *
 * <p>System properties are used to drive resolution because they sit at the top of the
 * precedence chain and, unlike environment variables, can be set from inside a JVM.
 * Every test restores what it changed so ordering cannot leak.
 */
@DisplayName("ConfigManager")
class ConfigManagerTest {

    @Nested
    @DisplayName("sandbox-only guard for SP-API traffic")
    class SandboxGuard {

        @ParameterizedTest(name = "accepts {0}")
        @ValueSource(strings = {
                "https://sandbox.sellingpartnerapi-na.amazon.com",
                "https://sandbox.sellingpartnerapi-eu.amazon.com",
                "https://sandbox.sellingpartnerapi-fe.amazon.com",
                "https://sandbox.sellingpartnerapi-na.amazon.com/orders/v0/orders",
        })
        void acceptsSandboxHosts(String url) {
            assertEquals(url, ConfigManager.requireSandboxUrl(url));
        }

        @ParameterizedTest(name = "accepts loopback {0}")
        @ValueSource(strings = {
                "http://localhost:8089",
                "http://127.0.0.1:8089",
                "http://localhost:1234/orders/v0/orders",
        })
        void acceptsLoopbackForStubs(String url) {
            assertEquals(url, ConfigManager.requireSandboxUrl(url));
        }

        /**
         * The cases that matter. Every one of these is a production endpoint or a
         * near-miss typo that would otherwise send real traffic to Amazon.
         */
        @ParameterizedTest(name = "rejects {0}")
        @ValueSource(strings = {
                "https://sellingpartnerapi-na.amazon.com",          // production
                "https://sellingpartnerapi-eu.amazon.com",          // production
                "https://sellingpartnerapi-fe.amazon.com",          // production
                "https://api.amazon.com",                           // LWA, not a data endpoint
                "https://sandbox-sellingpartnerapi-na.amazon.com",  // hyphen, not a subdomain
                "https://notsandbox.sellingpartnerapi-na.amazon.com",
                "https://evil.example.com",
        })
        void rejectsEverythingElse(String url) {
            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> ConfigManager.requireSandboxUrl(url));

            assertTrue(failure.getMessage().contains("sandbox-only"),
                    "The rejection must explain why, so it is not mistaken for a network fault");
        }

        @Test
        @DisplayName("a subdomain merely containing 'sandbox' is not enough")
        void requiresSandboxPrefixNotSubstring() {
            assertThrows(IllegalStateException.class,
                    () -> ConfigManager.requireSandboxUrl("https://mysandbox.sellingpartnerapi-na.amazon.com"));
        }

        @ParameterizedTest(name = "rejects unusable URL: \"{0}\"")
        @ValueSource(strings = {"", "   ", "not a url", "sandbox.sellingpartnerapi-na.amazon.com"})
        void rejectsUnparseableUrls(String url) {
            assertThrows(IllegalStateException.class, () -> ConfigManager.requireSandboxUrl(url));
        }

        @Test
        @DisplayName("rejects null rather than dereferencing it")
        void rejectsNull() {
            assertThrows(IllegalStateException.class, () -> ConfigManager.requireSandboxUrl(null));
        }

        @Test
        @DisplayName("host matching ignores case, so a capitalised host cannot slip past")
        void hostMatchingIsCaseInsensitive() {
            assertEquals("https://SANDBOX.sellingpartnerapi-na.amazon.com",
                    ConfigManager.requireSandboxUrl("https://SANDBOX.sellingpartnerapi-na.amazon.com"));
        }
    }

    @Nested
    @DisplayName("LWA endpoint guard")
    class LwaGuard {

        /** LWA has no sandbox host, so the production token endpoint is allowed here. */
        @Test
        @DisplayName("accepts the real LWA token endpoint")
        void acceptsLwaProduction() {
            String url = "https://api.amazon.com/auth/o2/token";
            assertEquals(url, ConfigManager.requireLwaUrl(url));
        }

        @Test
        @DisplayName("accepts a loopback stub")
        void acceptsLoopback() {
            assertEquals("http://localhost:9999/auth/o2/token",
                    ConfigManager.requireLwaUrl("http://localhost:9999/auth/o2/token"));
        }

        @ParameterizedTest(name = "rejects {0}")
        @ValueSource(strings = {
                "https://evil.example.com/auth/o2/token",
                "https://api.amazon.com.evil.example.com/token",
                "https://amazon.com.attacker.io/auth",
        })
        void rejectsCredentialExfiltrationTargets(String url) {
            assertThrows(IllegalStateException.class, () -> ConfigManager.requireLwaUrl(url));
        }
    }

    @Nested
    @DisplayName("value resolution")
    class Resolution {

        @Test
        @DisplayName("a system property beats the committed defaults")
        void systemPropertyWins() {
            withSystemProperty(ConfigManager.MARKETPLACE_ID, "OVERRIDDEN", () ->
                    assertEquals("OVERRIDDEN", ConfigManager.get().find(ConfigManager.MARKETPLACE_ID)));
        }

        @Test
        @DisplayName("falls back to the committed defaults when nothing overrides")
        void fallsBackToPropertiesFile() {
            assertEquals("ATVPDKIKX0DER", ConfigManager.get().marketplaceId());
        }

        @Test
        @DisplayName("values are trimmed, so a trailing space in .env is harmless")
        void valuesAreTrimmed() {
            withSystemProperty(ConfigManager.MARKETPLACE_ID, "  PADDED  ", () ->
                    assertEquals("PADDED", ConfigManager.get().find(ConfigManager.MARKETPLACE_ID)));
        }

        @Test
        @DisplayName("a blank override is treated as unset rather than as an empty value")
        void blankIsTreatedAsUnset() {
            withSystemProperty(ConfigManager.MARKETPLACE_ID, "   ", () ->
                    assertEquals("ATVPDKIKX0DER", ConfigManager.get().marketplaceId()));
        }

        @Test
        @DisplayName("a missing required key names itself and says how to fix it")
        void missingRequiredKeyExplainsItself() {
            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> ConfigManager.get().require("SP_API_DEFINITELY_NOT_SET"));

            assertAll(
                    () -> assertTrue(failure.getMessage().contains("SP_API_DEFINITELY_NOT_SET")),
                    () -> assertTrue(failure.getMessage().contains(".env")));
        }
    }

    @Nested
    @DisplayName("typed accessors")
    class TypedAccessors {

        @Test
        @DisplayName("parse numbers and booleans")
        void parsesTypes() {
            ConfigManager config = ConfigManager.get();
            withSystemProperty("SP_API_TEST_INT", "42", () ->
                    assertAll(
                            () -> assertEquals(42, config.intValue("SP_API_TEST_INT", 1)),
                            () -> assertEquals(42L, config.longValue("SP_API_TEST_INT", 1L)),
                            () -> assertEquals(42.0d, config.doubleValue("SP_API_TEST_INT", 1.0d), 1e-9)));
        }

        @Test
        @DisplayName("fall back when the key is absent")
        void fallsBackWhenAbsent() {
            ConfigManager config = ConfigManager.get();
            assertAll(
                    () -> assertEquals(7, config.intValue("SP_API_ABSENT", 7)),
                    () -> assertEquals(7L, config.longValue("SP_API_ABSENT", 7L)),
                    () -> assertTrue(config.booleanValue("SP_API_ABSENT", true)));
        }

        /**
         * A typo'd number must fail loudly at startup. Silently substituting the
         * default would mean the suite runs a different retry policy than the one
         * configured, and nothing would say so.
         */
        @Test
        @DisplayName("a non-numeric value fails loudly instead of silently defaulting")
        void nonNumericFailsLoudly() {
            withSystemProperty("SP_API_TEST_INT", "not-a-number", () -> {
                IllegalStateException failure = assertThrows(IllegalStateException.class,
                        () -> ConfigManager.get().intValue("SP_API_TEST_INT", 1));
                assertTrue(failure.getMessage().contains("not-a-number"));
            });
        }
    }

    @Nested
    @DisplayName("credential detection")
    class CredentialDetection {

        /**
         * A half-filled {@code .env} must degrade to "skip the live tests", not to
         * "send placeholder text to Amazon and report a confusing 401".
         */
        @Test
        @DisplayName("placeholder values from .env.example do not count as credentials")
        void placeholdersAreNotCredentials() {
            withSystemProperty(ConfigManager.LWA_CLIENT_ID, "amzn1.application-oa2-client.REPLACE_ME", () ->
                    withSystemProperty(ConfigManager.LWA_CLIENT_SECRET, "REPLACE_ME", () ->
                            withSystemProperty(ConfigManager.LWA_REFRESH_TOKEN, "Atzr|REPLACE_ME", () ->
                                    assertAll(
                                            () -> assertTrue(!ConfigManager.get().hasLiveCredentials()),
                                            () -> assertTrue(ConfigManager.get()
                                                    .missingCredentialsMessage().contains("skipped, not failed"))))));
        }

        @Test
        @DisplayName("the skip message names exactly which values are missing")
        void skipMessageNamesMissingKeys() {
            assertTrue(ConfigManager.get().missingCredentialsMessage()
                            .contains(ConfigManager.LWA_CLIENT_ID),
                    "A skip that does not say what is missing sends the reader hunting");
        }

        @Test
        @DisplayName("the startup banner never prints a raw secret")
        void bannerNeverPrintsSecrets() {
            String secret = "REAL-LOOKING-SECRET-VALUE";
            withSystemProperty(ConfigManager.LWA_CLIENT_SECRET, secret, () ->
                    assertTrue(!ConfigManager.get().describe().contains(secret),
                            "The startup banner leaked a credential"));
        }
    }

    // ---- Helpers ----------------------------------------------------------

    /** Sets a system property for the duration of {@code body}, then restores it. */
    private static void withSystemProperty(String key, String value, Runnable body) {
        String original = System.getProperty(key);
        try {
            System.setProperty(key, value);
            body.run();
        } finally {
            if (original == null) {
                System.clearProperty(key);
            } else {
                System.setProperty(key, original);
            }
        }
    }
}
