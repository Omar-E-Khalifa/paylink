package com.uni.paylink.integration.service;

import com.uni.paylink.integration.dto.BillerCode;
import com.uni.paylink.integration.dto.BillerPaymentRequest;
import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.dto.FailureReason;
import com.uni.paylink.integration.dto.InquiryRequest;
import com.uni.paylink.integration.dto.InquiryResult;
import com.uni.paylink.integration.service.BillerHttp.Reply;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Clock;
import java.time.Duration;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * ElectroCo (brief 2.4) on API v2: REST/JSON, fast, inquiry by meter, payment confirmed at once;
 * amounts in piasters and every request signed (see {@link ElectroCoMessages},
 * {@link ElectroCoSignature}). Translates only; the 10 s limit comes from configuration and
 * retries belong to Payment Processing (design doc section 3).
 */
public class ElectroCoAdapter implements BillerAdapter {

    private static final String API = "/api/v2";

    private final HttpClient http;
    private final JsonMapper json;
    private final String baseUrl;
    private final Duration timeout;
    private final ElectroCoSignature signature;
    private final Clock clock;

    public ElectroCoAdapter(HttpClient http, JsonMapper json, String baseUrl, Duration timeout, String secret,
            Clock clock) {
        this.http = http;
        this.json = json;
        this.baseUrl = baseUrl;
        this.timeout = timeout;
        this.signature = new ElectroCoSignature(secret);
        this.clock = clock;
    }

    @Override
    public BillerCode code() {
        return BillerCode.ELECTROCO;
    }

    @Override
    public InquiryResult inquire(InquiryRequest request) {
        String meter = request.fields().get(ElectroCoMessages.METER_NUMBER);
        if (meter == null || meter.isBlank()) {
            return InquiryResult.notFound(FailureReason.INVALID_ACCOUNT, "MISSING_" + ElectroCoMessages.METER_NUMBER);
        }
        Reply reply = BillerHttp.send(http, get(API + "/bills/", meter));
        if (!reply.answered()) {
            return InquiryResult.notFound(FailureReason.BILLER_UNAVAILABLE, reply.outcome().name());
        }
        try {
            if (reply.status() == 200) {
                ElectroCoMessages.Bill bill = json.readValue(reply.body(), ElectroCoMessages.Bill.class);
                if (bill.dueAmountPiasters() == null) {
                    return InquiryResult.notFound(FailureReason.UNKNOWN_ERROR, "BAD_RESPONSE");
                }
                return InquiryResult.found(ElectroCoMessages.fromPiasters(bill.dueAmountPiasters()), null);
            }
            if (reply.status() == 404) {
                String code = json.readValue(reply.body(), ElectroCoMessages.ErrorBody.class).reasonCode();
                return InquiryResult.notFound(ElectroCoMessages.reason(code), code);
            }
        } catch (JacksonException | IllegalArgumentException e) {
            return InquiryResult.notFound(FailureReason.UNKNOWN_ERROR, "BAD_RESPONSE");
        }
        return InquiryResult.notFound(FailureReason.BILLER_UNAVAILABLE, "HTTP_" + reply.status());
    }

    @Override
    public BillerResult pay(BillerPaymentRequest request) {
        String body = json.writeValueAsString(new ElectroCoMessages.PayRequest(request.paymentReference(),
                request.fields().get(ElectroCoMessages.METER_NUMBER), ElectroCoMessages.toPiasters(request.amount())));
        String path = API + "/payments";
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path));
        Reply reply = BillerHttp.send(http, signed(builder, "POST", path, body)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build());
        if (reply.outcome() == BillerHttp.Outcome.UNREACHABLE) {
            return BillerResult.failed(FailureReason.BILLER_UNAVAILABLE, "UNREACHABLE");
        }
        if (reply.outcome() == BillerHttp.Outcome.NO_ANSWER) {
            return BillerResult.timeout();
        }
        if (reply.status() == 200 || reply.status() == 422) {
            try {
                return result(json.readValue(reply.body(), ElectroCoMessages.PayResponse.class));
            } catch (JacksonException e) {
                return BillerResult.timeout();
            }
        }
        if (reply.status() == 401) {
            // ElectroCo refused the request itself (bad signature or clock), so it took no money.
            return BillerResult.failed(FailureReason.UNKNOWN_ERROR, errorCode(reply, "HTTP_401"));
        }
        return BillerResults.forUnexpectedStatus(reply.status());
    }

    @Override
    public BillerResult queryStatus(String paymentReference) {
        Reply reply = BillerHttp.send(http, get(API + "/payments/", paymentReference));
        if (reply.answered() && reply.status() == 200) {
            try {
                return result(json.readValue(reply.body(), ElectroCoMessages.PayResponse.class));
            } catch (JacksonException e) {
                return BillerResult.timeout();
            }
        }
        if (reply.answered() && reply.status() == 404) {
            // Not found is not a refusal: the payment stays Unknown until reconciliation (brief 2.5).
            return BillerResult.pending(null);
        }
        return BillerResult.timeout();
    }

    private static BillerResult result(ElectroCoMessages.PayResponse response) {
        if ("PAID".equals(response.paymentStatus())) {
            return BillerResult.success(response.receiptId());
        }
        if ("FAILED".equals(response.paymentStatus())) {
            return BillerResult.failed(ElectroCoMessages.reason(response.reasonCode()), response.reasonCode());
        }
        return BillerResult.timeout();
    }

    private String errorCode(Reply reply, String fallback) {
        try {
            String code = json.readValue(reply.body(), ElectroCoMessages.ErrorBody.class).reasonCode();
            return code == null ? fallback : code;
        } catch (JacksonException e) {
            return fallback;
        }
    }

    /** GET of {@code prefix + value}: the URL carries the encoded value, the signature the plain one. */
    private HttpRequest get(String prefix, String value) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + prefix + BillerHttp.segment(value)));
        return signed(builder, "GET", prefix + value, "").GET().build();
    }

    private HttpRequest.Builder signed(HttpRequest.Builder builder, String method, String path, String body) {
        long now = clock.instant().getEpochSecond();
        return builder.timeout(timeout)
                .header(ElectroCoMessages.TIMESTAMP_HEADER, Long.toString(now))
                .header(ElectroCoMessages.SIGNATURE_HEADER, signature.sign(method, path, now, body));
    }
}
