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
import java.net.ServerSocket;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** ElectroCo v1: REST/JSON, inquiry by meter number, payment confirmed immediately (brief 2.4). */
class ElectroCoAdapterTest {

    private static final Duration TIMEOUT = Duration.ofMillis(500);

    private static ElectroCoAdapter adapter(String url) {
        return new ElectroCoAdapter(HttpClient.newHttpClient(), JsonMapper.builder().build(), url, TIMEOUT);
    }

    private static InquiryRequest inquiry(String meter) {
        return new InquiryRequest(BillerCode.ELECTROCO, Map.of("meterNumber", meter));
    }

    private static BillerPaymentRequest payment(String reference) {
        return new BillerPaymentRequest(reference, BillerCode.ELECTROCO, Map.of("meterNumber", "123456"),
                new Money(new BigDecimal("350.00")));
    }

    // ---- ElectroCo inquiry ----

    @Test
    void inquiryAsksForTheMeterAndReturnsTheAmountDue() throws Exception {
        try (StubBiller electroCo = new StubBiller()
                .answer(200, "{\"meterNumber\":\"123456\",\"amountDue\":\"350.00\",\"currency\":\"EGP\"}")) {

            InquiryResult result = adapter(electroCo.url()).inquire(inquiry("123456"));

            assertTrue(result.found());
            assertEquals(new Money(new BigDecimal("350.00")), result.amountDue());
            assertEquals("GET", electroCo.last().method());
            assertEquals("/api/v1/bills/123456", electroCo.last().path());
        }
    }

    @Test
    void unknownMeterIsAnInvalidAccount() throws Exception {
        try (StubBiller electroCo = new StubBiller()
                .answer(404, "{\"errorCode\":\"EC_INVALID_METER\",\"message\":\"Meter number not found\"}")) {

            InquiryResult result = adapter(electroCo.url()).inquire(inquiry("000000"));

            assertFalse(result.found());
            assertEquals(FailureReason.INVALID_ACCOUNT, result.reason());
            assertEquals("EC_INVALID_METER", result.rawCode());
        }
    }

    @Test
    void inquiryWhileElectroCoIsDownSaysUnavailable() throws Exception {
        try (StubBiller electroCo = new StubBiller().answer(503, "{\"error\":\"SERVICE_UNAVAILABLE\"}")) {

            InquiryResult result = adapter(electroCo.url()).inquire(inquiry("123456"));

            assertFalse(result.found());
            assertEquals(FailureReason.BILLER_UNAVAILABLE, result.reason());
        }
    }

    // ---- ElectroCo payment ----

    @Test
    void paymentIsConfirmedImmediately() throws Exception {
        try (StubBiller electroCo = new StubBiller().answer(200,
                "{\"reference\":\"PL-1\",\"status\":\"PAID\",\"receiptNumber\":\"EC-R-1001\",\"paidAmount\":\"350.00\"}")) {

            BillerResult result = adapter(electroCo.url()).pay(payment("PL-1"));

            assertEquals(BillerStatus.SUCCESS, result.status());
            assertEquals("EC-R-1001", result.billerReference());
            StubBiller.Received sent = electroCo.last();
            assertEquals("POST", sent.method());
            assertEquals("/api/v1/payments", sent.path());
            assertTrue(sent.contentType().startsWith("application/json"), sent.contentType());
            assertTrue(sent.body().contains("\"reference\":\"PL-1\""), sent.body());
            assertTrue(sent.body().contains("\"meterNumber\":\"123456\""), sent.body());
            assertTrue(sent.body().contains("\"amount\":\"350.00\""), sent.body());
        }
    }

    @Test
    void refusedPaymentKeepsElectroCosCodeAndMapsTheReason() throws Exception {
        try (StubBiller electroCo = new StubBiller().answer(422,
                "{\"reference\":\"PL-2\",\"status\":\"FAILED\",\"errorCode\":\"EC_BILL_ALREADY_PAID\",\"message\":\"Bill already paid\"}")) {

            BillerResult result = adapter(electroCo.url()).pay(payment("PL-2"));

            assertEquals(BillerStatus.FAILED, result.status());
            assertEquals(FailureReason.BILL_ALREADY_PAID, result.reason());
            assertEquals("EC_BILL_ALREADY_PAID", result.rawCode());
        }
    }

    @Test
    void slowAnswerIsATimeoutNeverAFailure() throws Exception {
        try (StubBiller electroCo = new StubBiller().delay(2_000).answer(200,
                "{\"status\":\"PAID\",\"receiptNumber\":\"EC-R-1\"}")) {

            BillerResult result = adapter(electroCo.url()).pay(payment("PL-3"));

            assertEquals(BillerStatus.TIMEOUT, result.status());
            assertNull(result.reason());
        }
    }

    @Test
    void paymentWhileElectroCoIsDownFailsAsUnavailable() throws Exception {
        try (StubBiller electroCo = new StubBiller().answer(503, "{\"error\":\"SERVICE_UNAVAILABLE\"}")) {

            BillerResult result = adapter(electroCo.url()).pay(payment("PL-4"));

            assertEquals(BillerStatus.FAILED, result.status());
            assertEquals(FailureReason.BILLER_UNAVAILABLE, result.reason());
        }
    }

    @Test
    void unexpectedServerErrorIsUnknownBecauseTheMoneyMayHaveMoved() throws Exception {
        try (StubBiller electroCo = new StubBiller().answer(500, "{\"error\":\"INTERNAL\"}")) {

            assertEquals(BillerStatus.TIMEOUT, adapter(electroCo.url()).pay(payment("PL-5")).status());
        }
    }

    @Test
    void unreachableElectroCoFailsBecauseNothingWasSent() throws Exception {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        BillerResult result = adapter("http://127.0.0.1:" + closedPort).pay(payment("PL-6"));

        assertEquals(BillerStatus.FAILED, result.status());
        assertEquals(FailureReason.BILLER_UNAVAILABLE, result.reason());
    }

    // ---- status re-query (FR-13) ----

    @Test
    void reQueryFindsThePaidPayment() throws Exception {
        try (StubBiller electroCo = new StubBiller().answer(200,
                "{\"reference\":\"PL-7\",\"status\":\"PAID\",\"receiptNumber\":\"EC-R-1002\"}")) {

            BillerResult result = adapter(electroCo.url()).queryStatus("PL-7");

            assertEquals(BillerStatus.SUCCESS, result.status());
            assertEquals("EC-R-1002", result.billerReference());
            assertEquals("/api/v1/payments/PL-7", electroCo.last().path());
        }
    }

    @Test
    void reQueryThatFindsNothingKeepsWaitingForReconciliation() throws Exception {
        try (StubBiller electroCo = new StubBiller().answer(404, "{\"errorCode\":\"EC_PAYMENT_NOT_FOUND\"}")) {

            assertEquals(BillerStatus.PENDING, adapter(electroCo.url()).queryStatus("PL-8").status());
        }
    }

    @Test
    void codeIsElectroCo() {
        assertEquals(BillerCode.ELECTROCO, adapter("http://unused").code());
    }
}
