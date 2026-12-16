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
import java.time.Duration;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * TopUpNet (brief 2.4): REST/JSON, asynchronous. A top-up is answered "accepted" (PENDING, the
 * payment stays SENT_TO_BILLER) and the result arrives later at PayLink's callback URL.
 * A top-up has no bill, so the inquiry only checks that the number exists.
 */
public class TopUpNetAdapter implements BillerAdapter {

    private final HttpClient http;
    private final JsonMapper json;
    private final String baseUrl;
    private final Duration timeout;
    private final String callbackUrl;

    public TopUpNetAdapter(HttpClient http, JsonMapper json, String baseUrl, Duration timeout, String callbackUrl) {
        this.http = http;
        this.json = json;
        this.baseUrl = baseUrl;
        this.timeout = timeout;
        this.callbackUrl = callbackUrl;
    }

    @Override
    public BillerCode code() {
        return BillerCode.TOPUPNET;
    }

    @Override
    public InquiryResult inquire(InquiryRequest request) {
        String phone = request.fields().get(TopUpNetMessages.PHONE_NUMBER);
        if (phone == null || phone.isBlank()) {
            return InquiryResult.notFound(FailureReason.INVALID_ACCOUNT, "MISSING_" + TopUpNetMessages.PHONE_NUMBER);
        }
        Reply reply = BillerHttp.send(http, get("/v2/subscribers/" + BillerHttp.segment(phone)));
        if (!reply.answered()) {
            return InquiryResult.notFound(FailureReason.BILLER_UNAVAILABLE, reply.outcome().name());
        }
        if (reply.status() == 200) {
            return InquiryResult.found(null, null);
        }
        if (reply.status() == 404) {
            return InquiryResult.notFound(FailureReason.INVALID_ACCOUNT, "INVALID_MSISDN");
        }
        return InquiryResult.notFound(FailureReason.BILLER_UNAVAILABLE, "HTTP_" + reply.status());
    }

    @Override
    public BillerResult pay(BillerPaymentRequest request) {
        String body = json.writeValueAsString(new TopUpNetMessages.TopUpRequest(request.paymentReference(),
                request.fields().get(TopUpNetMessages.PHONE_NUMBER), request.amount().amount().toPlainString(),
                callbackUrl));
        Reply reply = BillerHttp.send(http, HttpRequest.newBuilder(URI.create(baseUrl + "/v2/topups"))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build());
        if (reply.outcome() == BillerHttp.Outcome.UNREACHABLE) {
            return BillerResult.failed(FailureReason.BILLER_UNAVAILABLE, "UNREACHABLE");
        }
        if (reply.outcome() == BillerHttp.Outcome.NO_ANSWER) {
            return BillerResult.timeout();
        }
        if (reply.status() == 202) {
            try {
                return BillerResult.pending(json.readValue(reply.body(), TopUpNetMessages.Accepted.class).txnId());
            } catch (JacksonException e) {
                return BillerResult.pending(null);
            }
        }
        if (reply.status() == 422) {
            try {
                String code = json.readValue(reply.body(), TopUpNetMessages.Rejected.class).code();
                return BillerResult.failed(TopUpNetMessages.reason(code), code);
            } catch (JacksonException e) {
                return BillerResult.failed(FailureReason.UNKNOWN_ERROR, "HTTP_422");
            }
        }
        return BillerResults.forUnexpectedStatus(reply.status());
    }

    @Override
    public BillerResult queryStatus(String paymentReference) {
        Reply reply = BillerHttp.send(http, get("/v2/topups/" + BillerHttp.segment(paymentReference)));
        if (reply.answered() && reply.status() == 404) {
            // Not found is not a refusal: the payment stays Unknown until reconciliation (brief 2.5).
            return BillerResult.pending(null);
        }
        if (!reply.answered() || reply.status() != 200) {
            return BillerResult.timeout();
        }
        try {
            return TopUpNetMessages.toResult(json.readValue(reply.body(), TopUpNetMessages.TopUpState.class));
        } catch (JacksonException | IllegalArgumentException e) {
            return BillerResult.timeout();
        }
    }

    private HttpRequest get(String path) {
        return HttpRequest.newBuilder(URI.create(baseUrl + path)).timeout(timeout).GET().build();
    }
}
