package com.portfolio.spapi.config;

import java.net.URI;
import java.util.Arrays;
import java.util.Optional;

/**
 * SP-API regional endpoints, restricted to the sandbox hosts.
 *
 * <p>Production endpoints are intentionally absent from this enum. There is no
 * constant to reach for and no code path that could resolve one, which is a
 * stronger guarantee than a runtime check alone.
 */
public enum Region {

    /** North America. Default marketplace: amazon.com (US). */
    NA("https://sandbox.sellingpartnerapi-na.amazon.com", "ATVPDKIKX0DER"),

    /** Europe. Default marketplace: amazon.de (DE). */
    EU("https://sandbox.sellingpartnerapi-eu.amazon.com", "A1PA6795UKMFR9"),

    /** Far East. Default marketplace: amazon.co.jp (JP). */
    FE("https://sandbox.sellingpartnerapi-fe.amazon.com", "A1VC38T7YXB528");

    private final String sandboxEndpoint;
    private final String defaultMarketplaceId;

    Region(String sandboxEndpoint, String defaultMarketplaceId) {
        this.sandboxEndpoint = sandboxEndpoint;
        this.defaultMarketplaceId = defaultMarketplaceId;
    }

    public String sandboxEndpoint() {
        return sandboxEndpoint;
    }

    public String defaultMarketplaceId() {
        return defaultMarketplaceId;
    }

    /**
     * Best-effort reverse lookup, used for logging and for the startup banner.
     * Returns empty for a loopback stub URL, which belongs to no region.
     */
    public static Optional<Region> fromBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return Optional.empty();
        }
        String host;
        try {
            host = URI.create(baseUrl.trim()).getHost();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        if (host == null) {
            return Optional.empty();
        }
        final String h = host.toLowerCase();
        return Arrays.stream(values())
                .filter(r -> h.equals(URI.create(r.sandboxEndpoint).getHost()))
                .findFirst();
    }
}
