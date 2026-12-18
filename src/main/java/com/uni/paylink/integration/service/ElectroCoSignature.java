package com.uni.paylink.integration.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * ElectroCo v2 request signing: lower-case hex HMAC-SHA256, keyed with the shared secret, of
 * {@code METHOD + "\n" + path + "\n" + epochSeconds + "\n" + body} (decoded path, no query; empty
 * body for GET). Contract: mock-billers/README.md.
 */
final class ElectroCoSignature {

    private final SecretKeySpec key;

    ElectroCoSignature(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("billers.electroco.secret is required for ElectroCo v2");
        }
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    String sign(String method, String path, long epochSeconds, String body) {
        String text = method + "\n" + path + "\n" + epochSeconds + "\n" + body;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("HmacSHA256 is not available", impossible);
        }
    }
}
