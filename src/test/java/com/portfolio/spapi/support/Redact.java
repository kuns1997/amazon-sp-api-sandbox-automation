package com.portfolio.spapi.support;

import java.util.regex.Pattern;

/**
 * Keeps secrets out of logs, reports and assertion messages.
 *
 * <p>This exists because the most common way a test suite leaks a credential is
 * not a hardcoded string -- it is a debug log or a report attachment that dumps a
 * token-bearing request or response verbatim.
 */
public final class Redact {

    private static final String MASK = "***REDACTED***";

    /** JSON fields whose values must never be printed. */
    private static final Pattern SENSITIVE_JSON_FIELD = Pattern.compile(
            "(\"(?:access_token|refresh_token|client_secret|id_token)\"\\s*:\\s*\")([^\"]*)(\")",
            Pattern.CASE_INSENSITIVE);

    /** Sensitive values in an x-www-form-urlencoded body. */
    private static final Pattern SENSITIVE_FORM_FIELD = Pattern.compile(
            "((?:client_secret|refresh_token|client_id)=)([^&\\s]*)",
            Pattern.CASE_INSENSITIVE);

    /** Headers that carry a bearer credential. */
    private static final Pattern SENSITIVE_HEADER = Pattern.compile(
            "(?im)^(x-amz-access-token|authorization)\\s*:\\s*.*$");

    private Redact() {
    }

    /** Masks every known secret-bearing shape in an arbitrary blob of text. */
    public static String text(String raw) {
        if (raw == null || raw.isEmpty()) {
            return raw;
        }
        String out = SENSITIVE_JSON_FIELD.matcher(raw).replaceAll("$1" + MASK + "$3");
        out = SENSITIVE_FORM_FIELD.matcher(out).replaceAll("$1" + MASK);
        out = SENSITIVE_HEADER.matcher(out).replaceAll(m -> m.group(1) + ": " + MASK);
        return out;
    }

    /**
     * Renders a single secret as a fingerprint: enough to tell two values apart
     * when debugging, never enough to use.
     */
    public static String value(String secret) {
        if (secret == null) {
            return "<null>";
        }
        if (secret.isBlank()) {
            return "<blank>";
        }
        int visible = Math.min(4, secret.length() / 4);
        return visible == 0
                ? MASK + " (len=" + secret.length() + ")"
                : secret.substring(0, visible) + "..." + MASK + " (len=" + secret.length() + ")";
    }
}
