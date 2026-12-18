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
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * ElectroCo API v2 (Phase 2 change request, brief 2.4): renamed fields, amounts in piasters and an
 * HMAC-SHA256 signature on every request. The rest of PayLink still speaks pounds and
 * {@code meterNumber}; only this adapter translates.
 */
class ElectroCoAdapterTest {

    private static final Duration TIMEOUT = Duration.ofMillis(500);
    private static final String SECRET = "test-electroco-secret";
    private static final Instant NOW = Instant.parse("2026-12-17T10:00:00Z");

    private static ElectroCoAdapter adapter(String url) {
        return new ElectroCoAdapter(HttpClient.newHttpClient(), JsonMapper.builder().build(), url, TIMEOUT,
                SECRET, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static InquiryRequest inquiry(String meter) {
        return new InquiryRequest(BillerCode.ELECTROCO, Map.of("meterNumber", meter));
    }

    private static BillerPaymentRequest payment(String reference, String amount) {
        return new BillerPaymentRequest(reference, BillerCode.ELECTROCO, Map.of("meterNumber", "123456"),
                new Money(new BigDecimal(amount)));
    }

    /** Computed here independently of the adapter, from the v2 contract in mock-billers/README.md. */
    private static String expectedSignature(String method, String path, String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String text = method + "\n" + path + "\n" + NOW.getEpochSecond() + "\n" + body;
        return HexFormat.of().formatHex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static void assertSigned(StubBiller.Received sent) throws Exception {
        assertEquals(String.valueOf(NOW.getEpochSecond()), sent.header("X-EC-Timestamp"));
        assertEquals(expectedSignature(sent.method(), sent.path(), sent.body()), sent.header("X-EC-Signature"));
    }

    // ---- inquiry ----

    @Test
    void inquiryUsesTheV2PathAndTurnsPiastersIntoPounds() throws Exception {
        try (StubBiller electroCo = new StubBiller()
                .answer(200, "{\"meterId\":\"123456\",\"dueAmountPiasters\":35000,\"currency\":\"EGP\"}")) {

            InquiryResult result = adapter(electroCo.url()).inquire(inquiry("123456"));

            assertTrue(result.found());
            assertEquals(new Money(new BigDecimal("350.00")), result.amountDue());
            assertEquals("GET", electroCo.last().method());
            assertEquals("/api/v2/bills/123456", electroCo.last().path());
            assertSigned(electroCo.last());
        }
    }

    @Test
    void unknownMeterIsAnInvalidAccount() throws Exception {
        try (StubBiller electroCo = new StubBiller()
                .answer(404, "{\"reasonCode\":\"EC_INVALID_METER\",\"message\":\"Meter number not found\"}")) {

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

    // ---- payment ----

    @Test
    void paymentSendsV2FieldsInPiastersSignedAndIsConfirmedAtOnce() throws Exception {
        try (StubBiller electroCo = new StubBiller().answer(200,
                "{\"clientReference\":\"PL-1\",\"paymentStatus\":\"PAID\",\"receiptId\":\"EC-R-1001\","
                        + "\"paidAmountPiasters\":35000}")) {

            BillerResult result = adapter(electroCo.url()).pay(payment("PL-1", "350.00"));

            assertEquals(BillerStatus.SUCCESS, result.status());
            assertEquals("EC-R-1001", result.billerReference());
            StubBiller.Received sent = electroCo.last();
            assertEquals("POST", sent.method());
            assertEquals("/api/v2/payments", sent.path());
            assertTrue(sent.contentType().startsWith("application/json"), sent.contentType());
            assertTrue(sent.body().contains("\"clientReference\":\"PL-1\""), sent.body());
            assertTrue(sent.body().contains("\"meterId\":\"123456\""), sent.body());
            assertTrue(sent.body().contains("\"amountPiasters\":35000"), sent.body());
            assertFalse(sent.body().contains("meterNumber"), "v1 names are gone: " + sent.body());
            assertSigned(sent);
        }
    }

    @Test
    void piastersAreExactForEveryAmount() throws Exception {
        try (StubBiller electroCo = new StubBiller().answer(200,
                "{\"clientReference\":\"PL-9\",\"paymentStatus\":\"PAID\",\"receiptId\":\"EC-R-9\"}")) {

            adapter(electroCo.url()).pay(payment("PL-9", "89.90"));
            assertTrue(electroCo.last().body().contains("\"amountPiasters\":8990"), electroCo.last().body());

            adapter(electroCo.url()).pay(payment("PL-10", "0.07"));
            assertTrue(electroCo.last().body().contains("\"amountPiasters\":7"), electroCo.last().body());
        }
    }

    @Test
    void refusedPaymentKeepsElectroCosCodeAndMapsTheReason() throws Exception {
        try (StubBiller electroCo = new StubBiller().answer(422,
                "{\"clientReference\":\"PL-2\",\"paymentStatus\":\"FAILED\",\"reasonCode\":\"EC_BILL_ALREADY_PAID\","
                        + "\"message\":\"Bill already paid\"}")) {

            BillerResult result = adapter(electroCo.url()).pay(payment("PL-2", "350.00"));

            assertEquals(BillerStatus.FAILED, result.status());
            assertEquals(FailureReason.BILL_ALREADY_PAID, result.reason());
            assertEquals("EC_BILL_ALREADY_PAID", result.rawCode());
        }
    }

    @Test
    void aRejectedSignatureFailsBecauseElectroCoDidNotTakeThePayment() throws Exception {
        try (StubBiller electroCo = new StubBiller().answer(401,
                "{\"reasonCode\":\"EC_BAD_SIGNATURE\",\"message\":\"Missing or wrong request signature\"}")) {

            BillerResult result = adapter(electroCo.url()).pay(payment("PL-11", "350.00"));

            assertEquals(BillerStatus.FAILED, result.status());
            assertEquals("EC_BAD_SIGNATURE", result.rawCode());
        }
    }

    @Test
    void slowAnswerIsATimeoutNeverAFailure() throws Exception {
        try (StubBiller electroCo = new StubBiller().delay(2_000).answer(200,
                "{\"paymentStatus\":\"PAID\",\"receiptId\":\"EC-R-1\"}")) {

            BillerResult result = adapter(electroCo.url()).pay(payment("PL-3", "350.00"));

            assertEquals(BillerStatus.TIMEOUT, result.status());
            assertNull(result.reason());
        }
    }

    @Test
    void paymentWhileElectroCoIsDownFailsAsUnavailable() throws Exception {
        try (StubBiller electroCo = new StubBiller().answer(503, "{\"error\":\"SERVICE_UNAVAILABLE\"}")) {

            BillerResult result = adapter(electroCo.url()).pay(payment("PL-4", "350.00"));

            assertEquals(BillerStatus.FAILED, result.status());
            assertEquals(FailureReason.BILLER_UNAVAILABLE, result.reason());
        }
    }

    @Test
    void unexpectedServerErrorIsUnknownBecauseTheMoneyMayHaveMoved() throws Exception {
        try (StubBiller electroCo = new StubBiller().answer(500, "{\"error\":\"INTERNAL\"}")) {

            assertEquals(BillerStatus.TIMEOUT, adapter(electroCo.url()).pay(payment("PL-5", "350.00")).status());
        }
    }

    @Test
    void unreachableElectroCoFailsBecauseNothingWasSent() throws Exception {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        BillerResult result = adapter("http://127.0.0.1:" + closedPort).pay(payment("PL-6", "350.00"));

        assertEquals(BillerStatus.FAILED, result.status());
        assertEquals(FailureReason.BILLER_UNAVAILABLE, result.reason());
    }

    // ---- status re-query (FR-13) ----

    @Test
    void reQueryFindsThePaidPaymentWithASignedRequest() throws Exception {
        try (StubBiller electroCo = new StubBiller().answer(200,
                "{\"clientReference\":\"PL-7\",\"paymentStatus\":\"PAID\",\"receiptId\":\"EC-R-1002\"}")) {

            BillerResult result = adapter(electroCo.url()).queryStatus("PL-7");

            assertEquals(BillerStatus.SUCCESS, result.status());
            assertEquals("EC-R-1002", result.billerReference());
            assertEquals("/api/v2/payments/PL-7", electroCo.last().path());
            assertSigned(electroCo.last());
        }
    }

    @Test
    void reQueryThatFindsNothingKeepsWaitingForReconciliation() throws Exception {
        try (StubBiller electroCo = new StubBiller().answer(404, "{\"reasonCode\":\"EC_PAYMENT_NOT_FOUND\"}")) {

            assertEquals(BillerStatus.PENDING, adapter(electroCo.url()).queryStatus("PL-8").status());
        }
    }

    @Test
    void codeIsElectroCo() {
        assertEquals(BillerCode.ELECTROCO, adapter("http://unused").code());
    }
}
