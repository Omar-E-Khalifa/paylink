package com.uni.paylink.integration.service;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where the billers are and how long to wait for them (brief 2.6: 10 s for live billers),
 * bound from {@code billers.*} in application.properties. Values live in configuration, not code.
 */
@ConfigurationProperties(prefix = "billers")
public record BillerProperties(Duration timeout, ElectroCo electroco, Endpoint aquaco, TopUpNet topupnet) {

    public BillerProperties {
        Objects.requireNonNull(timeout, "billers.timeout");
        Objects.requireNonNull(electroco, "billers.electroco");
        Objects.requireNonNull(aquaco, "billers.aquaco.url");
        Objects.requireNonNull(topupnet, "billers.topupnet.url");
    }

    public record Endpoint(String url) {
    }

    /** ElectroCo API v2: {@code secret} signs every request (HMAC-SHA256, shared with ElectroCo). */
    public record ElectroCo(String url, String secret) {
    }

    /** {@code callbackUrl}: PayLink's own URL that TopUpNet posts results to. */
    public record TopUpNet(String url, String callbackUrl) {
    }
}
