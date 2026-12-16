package com.uni.paylink.integration.service;

import com.uni.paylink.Money;
import com.uni.paylink.integration.dto.BillerCode;
import com.uni.paylink.integration.dto.BillerPaymentRequest;
import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.dto.FailureReason;
import com.uni.paylink.integration.dto.InquiryRequest;
import com.uni.paylink.integration.dto.InquiryResult;
import com.uni.paylink.integration.service.BillerHttp.Reply;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * ElectroCo (brief 2.4): REST/JSON, fast, inquiry by meter number, payment confirmed at once.
 * Translates only; the 10 s limit comes from configuration and retries belong to Payment
 * Processing (design doc section 3).
 */
public class ElectroCoAdapter implements BillerAdapter {

    private final HttpClient http;
    private final JsonMapper json;
    private final String baseUrl;
    private final Duration timeout;

    public ElectroCoAdapter(HttpClient http, JsonMapper json, String baseUrl, Duration timeout) {
        this.http = http;
        this.json = json;
        this.baseUrl = baseUrl;
        this.timeout = timeout;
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
        Reply reply = BillerHttp.send(http, get("/api/v1/bills/" + BillerHttp.segment(meter)));
        if (!reply.answered()) {
            return InquiryResult.notFound(FailureReason.BILLER_UNAVAILABLE, reply.outcome().name());
        }
        try {
            if (reply.status() == 200) {
                ElectroCoMessages.Bill bill = json.readValue(reply.body(), ElectroCoMessages.Bill.class);
                if (bill.amountDue() == null) {
                    return InquiryResult.notFound(FailureReason.UNKNOWN_ERROR, "BAD_RESPONSE");
                }
                return InquiryResult.found(new Money(new BigDecimal(bill.amountDue())), null);
            }
            if (reply.status() == 404) {
                String code = json.readValue(reply.body(), ElectroCoMessages.ErrorBody.class).errorCode();
                return InquiryResult.notFound(ElectroCoMessages.reason(code), code);
            }
        } catch (JacksonException | NumberFormatException e) {
            return InquiryResult.notFound(FailureReason.UNKNOWN_ERROR, "BAD_RESPONSE");
        }
        return InquiryResult.notFound(FailureReason.BILLER_UNAVAILABLE, "HTTP_" + reply.status());
    }

    @Override
    public BillerResult pay(BillerPaymentRequest request) {
        String body = json.writeValueAsString(new ElectroCoMessages.PayRequest(request.paymentReference(),
                request.fields().get(ElectroCoMessages.METER_NUMBER), request.amount().amount().toPlainString()));
        Reply reply = BillerHttp.send(http, HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/payments"))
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
        if (reply.status() == 200 || reply.status() == 422) {
            try {
                return result(json.readValue(reply.body(), ElectroCoMessages.PayResponse.class));
            } catch (JacksonException e) {
                return BillerResult.timeout();
            }
        }
        return BillerResults.forUnexpectedStatus(reply.status());
    }

    @Override
    public BillerResult queryStatus(String paymentReference) {
        Reply reply = BillerHttp.send(http, get("/api/v1/payments/" + BillerHttp.segment(paymentReference)));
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
        if ("PAID".equals(response.status())) {
            return BillerResult.success(response.receiptNumber());
        }
        if ("FAILED".equals(response.status())) {
            return BillerResult.failed(ElectroCoMessages.reason(response.errorCode()), response.errorCode());
        }
        return BillerResult.timeout();
    }

    private HttpRequest get(String path) {
        return HttpRequest.newBuilder(URI.create(baseUrl + path)).timeout(timeout).GET().build();
    }
}
