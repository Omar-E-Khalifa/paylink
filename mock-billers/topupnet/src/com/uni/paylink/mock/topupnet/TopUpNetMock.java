package com.uni.paylink.mock.topupnet;

import com.uni.paylink.mock.common.Amounts;
import com.uni.paylink.mock.common.Json;
import com.uni.paylink.mock.common.MockServer;
import com.uni.paylink.mock.common.MockServer.Request;
import com.uni.paylink.mock.common.MockServer.Response;
import com.uni.paylink.mock.common.Settlement;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * TopUpNet (brief 2.4): REST/JSON, asynchronous. A top-up is answered "ACCEPTED" (202) at once;
 * the real result is POSTed to the caller's callbackUrl later. duplicateCallback=true sends that
 * callback twice (hard case 6). The mode at the moment of the request decides the outcome.
 */
public final class TopUpNetMock {

    static final Set<String> FAILURES = Set.of("INVALID_MSISDN", "OPERATOR_REJECTED", "SYSTEM_ERROR");

    private static final Pattern EGYPT_MOBILE = Pattern.compile("01[0125]\\d{8}");
    private static final int CALLBACK_ATTEMPTS = 3;

    private static final class TopUp {
        final String clientRef;
        final String txnId;
        final String msisdn;
        final BigDecimal value;
        volatile String status = "PENDING";
        volatile String errorCode;

        TopUp(String clientRef, String txnId, String msisdn, BigDecimal value) {
            this.clientRef = clientRef;
            this.txnId = txnId;
            this.msisdn = msisdn;
            this.value = value;
        }
    }

    private final MockServer server;
    private final long defaultCallbackDelayMs;
    private final Map<String, TopUp> topUps = new ConcurrentHashMap<>();
    private final AtomicInteger txnIds = new AtomicInteger(500000);
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(4);
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    public TopUpNetMock(int port, long defaultCallbackDelayMs) {
        this.defaultCallbackDelayMs = defaultCallbackDelayMs;
        server = new MockServer("TopUpNet", port, FAILURES, true,
                () -> ThreadLocalRandom.current().nextLong(100, 500));
        server.onReset(topUps::clear);
        server.route("GET", "/v2/subscribers/([^/]+)", this::subscriber)
                .route("POST", "/v2/topups", this::topUp)
                .route("GET", "/v2/topups/([^/]+)", this::status);
    }

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "9003"));
        long delay = Long.parseLong(System.getenv().getOrDefault("CALLBACK_DELAY_MS", "5000"));
        new TopUpNetMock(port, delay).server.start();
    }

    /** Used for PayLink's inquiry step: is this a valid, active number? */
    private Response subscriber(Request r) {
        String msisdn = r.param(0);
        if (!EGYPT_MOBILE.matcher(msisdn).matches()) {
            return Response.json(404, Json.obj("code", "INVALID_MSISDN", "message", "Unknown mobile number"));
        }
        return Response.json(200, Json.obj("msisdn", msisdn, "status", "ACTIVE"));
    }

    private synchronized Response topUp(Request r) {
        Map<String, String> f = Json.parse(r.body());
        String clientRef = MockServer.required(f, "clientRef");
        String msisdn = MockServer.required(f, "msisdn");
        BigDecimal value = Amounts.parse(f.get("value"), "value");
        String callbackUrl = MockServer.required(f, "callbackUrl");
        if (!callbackUrl.startsWith("http://") && !callbackUrl.startsWith("https://")) {
            throw new IllegalArgumentException("callbackUrl must be an http(s) URL");
        }
        server.countPayRequest();

        TopUp existing = topUps.get(clientRef);
        if (existing != null) {
            server.log("duplicate clientRef " + clientRef + ", no new top-up, no new callback");
            return accepted(existing);
        }
        if (!EGYPT_MOBILE.matcher(msisdn).matches()) {
            return Response.json(422, Json.obj("clientRef", clientRef, "status", "REJECTED",
                    "code", "INVALID_MSISDN", "message", "Unknown mobile number"));
        }
        TopUp t = new TopUp(clientRef, "TN" + txnIds.incrementAndGet(), msisdn, value);
        topUps.put(clientRef, t);

        String forced = server.mode().failWith();
        boolean twice = server.mode().duplicateCallback();
        long delay = server.mode().callbackDelayMs() >= 0 ? server.mode().callbackDelayMs() : defaultCallbackDelayMs;
        scheduler.schedule(() -> finish(t, forced, callbackUrl, twice), delay, TimeUnit.MILLISECONDS);
        return accepted(t);
    }

    private Response status(Request r) {
        TopUp t = topUps.get(r.param(0));
        if (t == null) {
            return Response.json(404, Json.obj("code", "NOT_FOUND", "message", "No top-up with this clientRef"));
        }
        return Response.json(200, callbackBody(t));
    }

    private void finish(TopUp t, String forced, String callbackUrl, boolean twice) {
        if (topUps.get(t.clientRef) != t) {
            return; // reset happened in between
        }
        if (forced == null) {
            t.status = "SUCCESS";
            server.settlement().add(new Settlement.Line(t.clientRef, t.txnId, t.msisdn, t.value, Instant.now()));
        } else {
            t.status = "FAILED";
            t.errorCode = forced;
        }
        String body = callbackBody(t);
        deliver(callbackUrl, body, t.clientRef, 1);
        if (twice) {
            scheduler.schedule(() -> deliver(callbackUrl, body, t.clientRef, 1), 1, TimeUnit.SECONDS);
        }
    }

    private void deliver(String url, String body, String clientRef, int attempt) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            int code = http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
            server.log("callback for " + clientRef + " -> " + url + " answered " + code);
            if (code < 500) {
                return;
            }
        } catch (Exception e) {
            server.log("callback for " + clientRef + " failed (attempt " + attempt + "): " + e.getMessage());
        }
        if (attempt < CALLBACK_ATTEMPTS) {
            scheduler.schedule(() -> deliver(url, body, clientRef, attempt + 1), 2, TimeUnit.SECONDS);
        }
    }

    private static Response accepted(TopUp t) {
        return Response.json(202, Json.obj("clientRef", t.clientRef, "txnId", t.txnId, "status", "ACCEPTED"));
    }

    private static String callbackBody(TopUp t) {
        return Json.obj("clientRef", t.clientRef, "txnId", t.txnId, "status", t.status,
                "errorCode", t.errorCode, "value", t.value.toPlainString());
    }
}
