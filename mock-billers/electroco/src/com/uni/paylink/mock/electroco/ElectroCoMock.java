package com.uni.paylink.mock.electroco;

import com.uni.paylink.mock.common.Amounts;
import com.uni.paylink.mock.common.Json;
import com.uni.paylink.mock.common.MockServer;
import com.uni.paylink.mock.common.MockServer.Request;
import com.uni.paylink.mock.common.MockServer.Response;
import com.uni.paylink.mock.common.Settlement;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ElectroCo (brief 2.4): REST/JSON, fast (under 1 s), inquiry by meter number, payment confirmed
 * immediately.
 *
 * <p>v1 ({@code /api/v1}) takes amounts in EGP pounds. v2 ({@code /api/v2}) is the Phase 2 change
 * request: renamed fields, amounts in piasters, and every request signed with HMAC-SHA256 (see
 * {@link ElectroCoV2}). Both versions run side by side on the same bills and payments, as a real
 * biller would during a migration.
 */
public final class ElectroCoMock {

    static final Set<String> FAILURES = Set.of(
            "EC_INVALID_METER", "EC_BILL_ALREADY_PAID", "EC_PAYMENT_REFUSED", "EC_SYSTEM_ERROR");

    private static final Map<String, String> SEED_BILLS = Map.of(
            "123456", "350.00",
            "111111", "89.90",
            "999999", "1200.00");

    record Outcome(String reference, boolean paid, String receiptNumber, String errorCode,
                   BigDecimal amount) {
    }

    private final MockServer server;
    private final Map<String, BigDecimal> bills = new ConcurrentHashMap<>();
    private final Map<String, Outcome> payments = new ConcurrentHashMap<>();
    private final AtomicInteger receipts = new AtomicInteger(1000);

    public ElectroCoMock(int port) {
        server = new MockServer("ElectroCo", port, FAILURES, false,
                () -> ThreadLocalRandom.current().nextLong(50, 300));
        resetData();
        server.onReset(this::resetData);
        server.route("GET", "/api/v1/bills/([^/]+)", this::inquire)
                .route("POST", "/api/v1/payments", this::pay)
                .route("GET", "/api/v1/payments/([^/]+)", this::status)
                .route("POST", "/admin/bills", this::setBill);
        ElectroCoV2 v2 = new ElectroCoV2(this, System.getenv().getOrDefault("ELECTROCO_V2_SECRET",
                ElectroCoV2.DEV_SECRET));
        server.route("GET", "/api/v2/bills/([^/]+)", v2::inquire)
                .route("POST", "/api/v2/payments", v2::pay)
                .route("GET", "/api/v2/payments/([^/]+)", v2::status);
    }

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "9001"));
        new ElectroCoMock(port).server.start();
    }

    private void resetData() {
        bills.clear();
        SEED_BILLS.forEach((meter, amount) -> bills.put(meter, new BigDecimal(amount)));
        payments.clear();
    }

    /** The amount due on a meter, or null when the meter is unknown. Shared with v2. */
    BigDecimal due(String meter) {
        return bills.get(meter);
    }

    /** Pays a bill once per reference; a repeated reference gets the first result. Shared with v2. */
    synchronized Outcome payOnce(String reference, String meter, BigDecimal amount) {
        server.countPayRequest();
        Outcome previous = payments.get(reference);
        if (previous != null) {
            server.log("duplicate reference " + reference + ", returning the first result");
            return previous;
        }
        Outcome outcome;
        BigDecimal due = bills.get(meter);
        String forced = server.mode().failWith();
        if (forced != null) {
            outcome = failed(reference, forced);
        } else if (due == null) {
            outcome = failed(reference, "EC_INVALID_METER");
        } else if (due.signum() == 0) {
            outcome = failed(reference, "EC_BILL_ALREADY_PAID");
        } else {
            String receipt = "EC-R-" + receipts.incrementAndGet();
            bills.put(meter, due.subtract(amount).max(BigDecimal.ZERO.setScale(2)));
            server.settlement().add(new Settlement.Line(reference, receipt, meter, amount, Instant.now()));
            outcome = new Outcome(reference, true, receipt, null, amount);
        }
        payments.put(reference, outcome);
        return outcome;
    }

    /** The stored result of a reference, or null when ElectroCo never received it. Shared with v2. */
    Outcome outcome(String reference) {
        return payments.get(reference);
    }

    void log(String message) {
        server.log(message);
    }

    private Response inquire(Request r) {
        String meter = r.param(0);
        BigDecimal due = bills.get(meter);
        if (due == null) {
            return Response.json(404, Json.obj("errorCode", "EC_INVALID_METER",
                    "message", message("EC_INVALID_METER")));
        }
        return Response.json(200, Json.obj("meterNumber", meter,
                "amountDue", due.toPlainString(), "currency", "EGP"));
    }

    private Response pay(Request r) {
        Map<String, String> f = Json.parse(r.body());
        String reference = MockServer.required(f, "reference");
        String meter = MockServer.required(f, "meterNumber");
        BigDecimal amount = Amounts.parse(f.get("amount"), "amount");
        return payResponse(payOnce(reference, meter, amount));
    }

    private Response status(Request r) {
        Outcome o = payments.get(r.param(0));
        if (o == null) {
            return Response.json(404, Json.obj("errorCode", "EC_PAYMENT_NOT_FOUND",
                    "message", "No payment with this reference"));
        }
        return Response.json(200, body(o));
    }

    private Response setBill(Request r) {
        Map<String, String> f = Json.parse(r.body());
        String meter = MockServer.required(f, "meterNumber");
        BigDecimal amount = new BigDecimal(MockServer.required(f, "amountDue")).setScale(2);
        bills.put(meter, amount);
        return Response.json(200, Json.obj("meterNumber", meter, "amountDue", amount.toPlainString()));
    }

    private Response payResponse(Outcome o) {
        return Response.json(o.paid() ? 200 : 422, body(o));
    }

    private static String body(Outcome o) {
        return o.paid()
                ? Json.obj("reference", o.reference(), "status", "PAID",
                        "receiptNumber", o.receiptNumber(), "paidAmount", o.amount().toPlainString())
                : Json.obj("reference", o.reference(), "status", "FAILED",
                        "errorCode", o.errorCode(), "message", message(o.errorCode()));
    }

    private static Outcome failed(String reference, String code) {
        return new Outcome(reference, false, null, code, null);
    }

    static String message(String code) {
        return switch (code) {
            case "EC_INVALID_METER" -> "Meter number not found";
            case "EC_BILL_ALREADY_PAID" -> "Bill already paid";
            case "EC_PAYMENT_REFUSED" -> "Payment refused";
            default -> "Internal error at ElectroCo";
        };
    }
}
