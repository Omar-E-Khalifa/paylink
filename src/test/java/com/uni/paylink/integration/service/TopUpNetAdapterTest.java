package com.uni.paylink.integration.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uni.paylink.Money;
import com.uni.paylink.integration.dto.BillerCode;
import com.uni.paylink.integration.dto.BillerPaymentRequest;
import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.dto.BillerStatus;
import com.uni.paylink.integration.dto.FailureReason;
import com.uni.paylink.integration.dto.InquiryRequest;
import com.uni.paylink.integration.dto.InquiryResult;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** TopUpNet: REST/JSON, answers "accepted" first and the result comes later by callback. */
class TopUpNetAdapterTest {

    private static final String CALLBACK = "http://paylink.test/api/integration/callbacks/topupnet";

    private static TopUpNetAdapter adapter(String url) {
        return new TopUpNetAdapter(HttpClient.newHttpClient(), JsonMapper.builder().build(), url,
                Duration.ofSeconds(5), CALLBACK);
    }

    private static BillerPaymentRequest topUp(String reference, String phone) {
        return new BillerPaymentRequest(reference, BillerCode.TOPUPNET, Map.of("phoneNumber", phone),
                new Money(new BigDecimal("50.00")));
    }

    // ---- TopUpNet accepted response ----

    @Test
    void topUpIsAcceptedAndStaysPendingUntilTheCallback() throws Exception {
        try (StubBiller topUpNet = new StubBiller()
                .answer(202, "{\"clientRef\":\"PL-20\",\"txnId\":\"TN500001\",\"status\":\"ACCEPTED\"}")) {

            BillerResult result = adapter(topUpNet.url()).pay(topUp("PL-20", "01012345678"));

            assertEquals(BillerStatus.PENDING, result.status());
            assertEquals("TN500001", result.billerReference());
            StubBiller.Received sent = topUpNet.last();
            assertEquals("/v2/topups", sent.path());
            assertTrue(sent.body().contains("\"clientRef\":\"PL-20\""), sent.body());
            assertTrue(sent.body().contains("\"msisdn\":\"01012345678\""), sent.body());
            assertTrue(sent.body().contains("\"value\":\"50.00\""), sent.body());
            assertTrue(sent.body().contains("\"callbackUrl\":\"" + CALLBACK + "\""), sent.body());
        }
    }

    @Test
    void invalidNumberIsRefusedAtOnce() throws Exception {
        try (StubBiller topUpNet = new StubBiller().answer(422,
                "{\"clientRef\":\"PL-21\",\"status\":\"REJECTED\",\"code\":\"INVALID_MSISDN\"}")) {

            BillerResult result = adapter(topUpNet.url()).pay(topUp("PL-21", "123"));

            assertEquals(BillerStatus.FAILED, result.status());
            assertEquals(FailureReason.INVALID_ACCOUNT, result.reason());
            assertEquals("INVALID_MSISDN", result.rawCode());
        }
    }

    // ---- inquiry: a top-up has no bill, only a number to check ----

    @Test
    void activeNumberIsFoundWithNoAmountDue() throws Exception {
        try (StubBiller topUpNet = new StubBiller().answer(200, "{\"msisdn\":\"01012345678\",\"status\":\"ACTIVE\"}")) {

            InquiryResult result = adapter(topUpNet.url())
                    .inquire(new InquiryRequest(BillerCode.TOPUPNET, Map.of("phoneNumber", "01012345678")));

            assertTrue(result.found());
            assertNull(result.amountDue());
            assertEquals("/v2/subscribers/01012345678", topUpNet.last().path());
        }
    }

    @Test
    void unknownNumberIsAnInvalidAccount() throws Exception {
        try (StubBiller topUpNet = new StubBiller().answer(404, "{\"code\":\"INVALID_MSISDN\"}")) {

            InquiryResult result = adapter(topUpNet.url())
                    .inquire(new InquiryRequest(BillerCode.TOPUPNET, Map.of("phoneNumber", "123")));

            assertFalse(result.found());
            assertEquals(FailureReason.INVALID_ACCOUNT, result.reason());
        }
    }

    // ---- status re-query ----

    @Test
    void reQueryReadsSuccessFailureAndStillPending() throws Exception {
        try (StubBiller topUpNet = new StubBiller()) {
            topUpNet.answer(200, "{\"clientRef\":\"PL-1\",\"txnId\":\"TN1\",\"status\":\"SUCCESS\",\"errorCode\":null}");
            assertEquals(BillerStatus.SUCCESS, adapter(topUpNet.url()).queryStatus("PL-1").status());

            topUpNet.answer(200, "{\"clientRef\":\"PL-1\",\"txnId\":\"TN1\",\"status\":\"FAILED\",\"errorCode\":\"OPERATOR_REJECTED\"}");
            BillerResult failed = adapter(topUpNet.url()).queryStatus("PL-1");
            assertEquals(BillerStatus.FAILED, failed.status());
            assertEquals(FailureReason.BILLER_REFUSED, failed.reason());

            topUpNet.answer(200, "{\"clientRef\":\"PL-1\",\"txnId\":\"TN1\",\"status\":\"PENDING\",\"errorCode\":null}");
            assertEquals(BillerStatus.PENDING, adapter(topUpNet.url()).queryStatus("PL-1").status());

            assertEquals("/v2/topups/PL-1", topUpNet.last().path());
        }
    }

    @Test
    void codeIsTopUpNet() {
        assertEquals(BillerCode.TOPUPNET, adapter("http://unused").code());
    }
}
