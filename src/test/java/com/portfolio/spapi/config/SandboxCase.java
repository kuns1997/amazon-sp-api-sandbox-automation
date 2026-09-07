package com.portfolio.spapi.config;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * The named test cases the SP-API static sandbox recognises.
 *
 * <h2>Why these are not string literals in the feature files</h2>
 * The sandbox matches on exact magic values — {@code TEST_CASE_200} and friends — rather
 * than on real data, so those strings are load-bearing protocol constants. Restating
 * them in Gherkin caused two problems at once.
 *
 * <p>The first is duplication: {@code "TEST_CASE_200"} appeared in a dozen scenarios and
 * again in the client. If Amazon renames a case, or a scenario needs to point at a
 * different one, that is a find-and-replace across files with no compiler to catch a
 * miss.
 *
 * <p>The second is that the magic value says nothing about what it is <em>for</em>.
 * {@code TEST_CASE_200} and {@code TEST_CASE_IBA_200} are not obviously "the unshipped
 * merchant-fulfilled order" and "the shipped Amazon-fulfilled order", and a scenario
 * written in terms of the former reads as configuration rather than as a specification.
 * The labels below are what the feature files use, so a scenario states its intent and
 * this enum owns the translation.
 *
 * <p>Each value resolves through {@link ConfigManager} at call time rather than being a
 * compile-time constant, so a case can be overridden per environment without a rebuild —
 * which is what makes this externalised configuration rather than a second hardcoding.
 *
 * <p>Note that {@link #ORDERS_SINGLE_PAGE} and {@link #ORDER_MFN_UNSHIPPED} deliberately
 * resolve to the same magic value. Amazon reuses {@code TEST_CASE_200} for both the
 * order-list and the order-detail operation, but they are different cases with different
 * expectations, and collapsing them into one name would make a change to either affect
 * both.
 */
public enum SandboxCase {

    // ---- Orders list ------------------------------------------------------

    /** A complete result set: orders, and no {@code NextToken}. */
    ORDERS_SINGLE_PAGE("single page", "SP_API_CASE_ORDERS_SINGLE_PAGE", "TEST_CASE_200"),

    /** A truncated result set: page one plus a {@code NextToken}. */
    ORDERS_PAGINATED("paginated", "SP_API_CASE_ORDERS_PAGINATED", "TEST_CASE_200_NEXT_TOKEN"),

    /** The documented 400 for the order-list operation. */
    ORDERS_INVALID("invalid request", "SP_API_CASE_ORDERS_INVALID", "TEST_CASE_400"),

    // ---- Order detail -----------------------------------------------------

    /** Merchant-fulfilled and still unshipped, with an Easy Ship status. */
    ORDER_MFN_UNSHIPPED("merchant fulfilled", "SP_API_CASE_ORDER_MFN", "TEST_CASE_200"),

    /** Amazon-fulfilled and already shipped, with no Easy Ship status. */
    ORDER_AFN_SHIPPED("Amazon fulfilled", "SP_API_CASE_ORDER_AFN", "TEST_CASE_IBA_200"),

    /** The documented 400 for the order-detail operation. */
    ORDER_INVALID("invalid order id", "SP_API_CASE_ORDER_INVALID", "TEST_CASE_400"),

    /**
     * A syntactically valid order id that no order has.
     *
     * <p>Not an Amazon-documented case — it is asserted against a stub, because the
     * sandbox has no order it will admit to not having.
     */
    ORDER_UNKNOWN("unknown order id", "SP_API_CASE_ORDER_UNKNOWN", "TEST-ORDER-NO-SUCH-ID");

    private final String label;
    private final String configKey;
    private final String fallback;

    SandboxCase(String label, String configKey, String fallback) {
        this.label = label;
        this.configKey = configKey;
        this.fallback = fallback;
    }

    /** The phrase feature files use to name this case. */
    public String label() {
        return label;
    }

    /** The value actually sent to the sandbox, overridable per environment. */
    public String value() {
        return ConfigManager.get().orElse(configKey, fallback);
    }

    /**
     * Resolves the phrase from a feature file, case-insensitively.
     *
     * @throws IllegalArgumentException naming every valid label, because the alternative
     *         is a scenario that sends the literal phrase to Amazon and fails with a
     *         confusing 400 about an input the reader never typed
     */
    public static SandboxCase fromLabel(String label) {
        String wanted = label == null ? "" : label.strip().toLowerCase(Locale.ROOT);

        return Arrays.stream(values())
                .filter(sandboxCase -> sandboxCase.label.toLowerCase(Locale.ROOT).equals(wanted))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "No sandbox case is named \"" + label + "\". Valid names are: "
                                + Arrays.stream(values())
                                .map(c -> '"' + c.label + '"')
                                .collect(Collectors.joining(", "))));
    }

    /** Resolves a label straight to the value to send. */
    public static String valueOfLabel(String label) {
        return fromLabel(label).value();
    }

    @Override
    public String toString() {
        return label + " (" + value() + ")";
    }
}
