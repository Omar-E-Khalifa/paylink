package com.uni.paylink.mock.electroco;

import com.uni.paylink.mock.common.Json;
import com.uni.paylink.mock.common.MockServer;
import com.uni.paylink.mock.common.MockServer.Request;
import com.uni.paylink.mock.common.MockServer.Response;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * ElectroCo API v2, the Phase 2 change request (brief 2.4). Compared with v1:
 * <ul>
 *   <li>renamed fields: meterNumber -> meterId, reference -> clientReference, amountDue ->
 *       dueAmountPiasters, amount -> amountPiasters, status -> paymentStatus, receiptNumber ->
 *       receiptId, errorCode -> reasonCode;</li>
 *   <li>amounts are whole piasters (JSON integers): 350.00 EGP is 35000;</li>
 *   <li>every request carries {@code X-EC-Timestamp} (epoch seconds) and {@code X-EC-Signature},
 *       the lower-case hex HMAC-SHA256 of {@code METHOD + "\n" + path + "\n" + timestamp + "\n" + body}
 *       with the shared secret ({@code ELECTROCO_V2_SECRET}). The path is the decoded path without
 *       the query; the body is empty for GET. A missing or wrong signature is 401
 *       {@code EC_BAD_SIGNATURE}; a timestamp more than 5 minutes away is 401
 *       {@code EC_STALE_REQUEST}.</li>
 * </ul>
 */
final class ElectroCoV2 {

    /** Development secret; docker compose and PayLink use the same default. */
    static final String DEV_SECRET = "electroco-v2-dev-secret";

    private static final long MAX_SKEW_SECONDS = 300;

    private final ElectroCoMock electroCo;
    private final byte[] secret;

    ElectroCoV2(ElectroCoMock electroCo, String secret) {
        this.electroCo = electroCo;
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    Response inquire(Request r) {
        Response refused = verify(r);
        if (refused != null) {
            return refused;
        }
        String meter = r.param(0);
        BigDecimal due = electroCo.due(meter);
        if (due == null) {
            return error(404, "EC_INVALID_METER");
        }
        return Response.json(200, Json.obj("meterId", meter, "dueAmountPiasters", piasters(due),
                "currency", "EGP"));
    }

    Response pay(Request r) {
        Response refused = verify(r);
        if (refused != null) {
            return refused;
        }
        Map<String, String> f = Json.parse(r.body());
        String reference = MockServer.required(f, "clientReference");
        String meter = MockServer.required(f, "meterId");
        BigDecimal amount = pounds(MockServer.required(f, "amountPiasters"));
        ElectroCoMock.Outcome outcome = electroCo.payOnce(reference, meter, amount);
        return Response.json(outcome.paid() ? 200 : 422, body(outcome));
    }

    Response status(Request r) {
        Response refused = verify(r);
        if (refused != null) {
            return refused;
        }
        ElectroCoMock.Outcome outcome = electroCo.outcome(r.param(0));
        if (outcome == null) {
            return error(404, "EC_PAYMENT_NOT_FOUND");
        }
        return Response.json(200, body(outcome));
    }

    private Response verify(Request r) {
        String timestamp = r.header("X-EC-Timestamp");
        String signature = r.header("X-EC-Signature");
        if (timestamp == null || signature == null) {
            electroCo.log("v2 request without a signature: " + r.method() + " " + r.path());
            return error(401, "EC_BAD_SIGNATURE");
        }
        long sentAt;
        try {
            sentAt = Long.parseLong(timestamp.trim());
        } catch (NumberFormatException e) {
            return error(401, "EC_BAD_SIGNATURE");
        }
        if (Math.abs(Instant.now().getEpochSecond() - sentAt) > MAX_SKEW_SECONDS) {
            return error(401, "EC_STALE_REQUEST");
        }
        String expected = sign(r.method() + "\n" + r.path() + "\n" + timestamp.trim() + "\n"
                + (r.body() == null ? "" : r.body()));
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                signature.trim().toLowerCase().getBytes(StandardCharsets.UTF_8))) {
            electroCo.log("v2 request with a wrong signature: " + r.method() + " " + r.path());
            return error(401, "EC_BAD_SIGNATURE");
        }
        return null;
    }

    private String sign(String text) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String body(ElectroCoMock.Outcome o) {
        return o.paid()
                ? Json.obj("clientReference", o.reference(), "paymentStatus", "PAID",
                        "receiptId", o.receiptNumber(), "paidAmountPiasters", piasters(o.amount()))
                : Json.obj("clientReference", o.reference(), "paymentStatus", "FAILED",
                        "reasonCode", o.errorCode(), "message", ElectroCoMock.message(o.errorCode()));
    }

    private static Response error(int status, String code) {
        String message = switch (code) {
            case "EC_BAD_SIGNATURE" -> "Missing or wrong request signature";
            case "EC_STALE_REQUEST" -> "Request timestamp is more than 5 minutes away";
            case "EC_PAYMENT_NOT_FOUND" -> "No payment with this reference";
            default -> ElectroCoMock.message(code);
        };
        return Response.json(status, Json.obj("reasonCode", code, "message", message));
    }

    private static long piasters(BigDecimal pounds) {
        return pounds.movePointRight(2).longValueExact();
    }

    private static BigDecimal pounds(String piasters) {
        long value;
        try {
            value = Long.parseLong(piasters.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("amountPiasters must be a whole number of piasters: " + piasters);
        }
        if (value <= 0) {
            throw new IllegalArgumentException("amountPiasters must be > 0");
        }
        return BigDecimal.valueOf(value, 2);
    }
}
