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

/**
 * AquaCo (brief 2.4): SOAP-style XML over HTTP, slower (2 to 4 s), different field names and
 * error codes, and it refuses payments above the bill (result code 205).
 */
public class AquaCoAdapter implements BillerAdapter {

    private final HttpClient http;
    private final URI endpoint;
    private final Duration timeout;

    public AquaCoAdapter(HttpClient http, String baseUrl, Duration timeout) {
        this.http = http;
        this.endpoint = URI.create(baseUrl + "/AquaService");
        this.timeout = timeout;
    }

    @Override
    public BillerCode code() {
        return BillerCode.AQUACO;
    }

    @Override
    public InquiryResult inquire(InquiryRequest request) {
        String account = request.fields().get(AquaCoMessages.ACCOUNT_NUMBER);
        if (account == null || account.isBlank()) {
            return InquiryResult.notFound(FailureReason.INVALID_ACCOUNT, "MISSING_" + AquaCoMessages.ACCOUNT_NUMBER);
        }
        Reply reply = send(AquaCoMessages.billInquiry(account));
        if (!reply.answered() || reply.status() != 200) {
            return InquiryResult.notFound(FailureReason.BILLER_UNAVAILABLE,
                    reply.answered() ? "HTTP_" + reply.status() : reply.outcome().name());
        }
        try {
            AquaCoMessages.Answer answer = AquaCoMessages.parse(reply.body());
            String code = answer.resultCode();
            if (!AquaCoMessages.SUCCESS.equals(code)) {
                return InquiryResult.notFound(AquaCoMessages.reason(code), code);
            }
            Money due = new Money(new BigDecimal(answer.value("DueAmt").orElseThrow(
                    () -> new IllegalArgumentException("No DueAmt"))));
            return InquiryResult.found(due, null);
        } catch (IllegalArgumentException e) {
            return InquiryResult.notFound(FailureReason.UNKNOWN_ERROR, "BAD_RESPONSE");
        }
    }

    @Override
    public BillerResult pay(BillerPaymentRequest request) {
        Reply reply = send(AquaCoMessages.payBill(request.paymentReference(),
                request.fields().get(AquaCoMessages.ACCOUNT_NUMBER), request.amount().amount().toPlainString()));
        if (reply.outcome() == BillerHttp.Outcome.UNREACHABLE) {
            return BillerResult.failed(FailureReason.BILLER_UNAVAILABLE, "UNREACHABLE");
        }
        if (reply.outcome() == BillerHttp.Outcome.NO_ANSWER) {
            return BillerResult.timeout();
        }
        if (reply.status() != 200) {
            return BillerResults.forUnexpectedStatus(reply.status());
        }
        try {
            AquaCoMessages.Answer answer = AquaCoMessages.parse(reply.body());
            String code = answer.resultCode();
            if (AquaCoMessages.SUCCESS.equals(code)) {
                return BillerResult.success(answer.value("AquaRef").orElse(null));
            }
            return BillerResult.failed(AquaCoMessages.reason(code), code);
        } catch (IllegalArgumentException e) {
            // An answer we cannot read does not tell us whether AquaCo took the money.
            return BillerResult.timeout();
        }
    }

    @Override
    public BillerResult queryStatus(String paymentReference) {
        Reply reply = send(AquaCoMessages.txnStatus(paymentReference));
        if (!reply.answered() || reply.status() != 200) {
            return BillerResult.timeout();
        }
        try {
            AquaCoMessages.Answer answer = AquaCoMessages.parse(reply.body());
            String code = answer.resultCode();
            if (AquaCoMessages.TXN_NOT_FOUND.equals(code)) {
                // Not found is not a refusal: the payment stays Unknown until reconciliation (brief 2.5).
                return BillerResult.pending(null);
            }
            String state = answer.value("TxnState").orElse("");
            if (AquaCoMessages.SUCCESS.equals(code) && "PAID".equals(state)) {
                return BillerResult.success(answer.value("AquaRef").orElse(null));
            }
            if (AquaCoMessages.SUCCESS.equals(code) && "FAILED".equals(state)) {
                String error = answer.value("ErrorCode").orElse(null);
                return BillerResult.failed(AquaCoMessages.reason(error), error);
            }
            return BillerResult.timeout();
        } catch (IllegalArgumentException e) {
            return BillerResult.timeout();
        }
    }

    private Reply send(String xml) {
        return BillerHttp.send(http, HttpRequest.newBuilder(endpoint)
                .timeout(timeout)
                .header("Content-Type", "text/xml; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(xml))
                .build());
    }
}
