package com.uni.paylink.integration.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

/**
 * AquaCo: SOAP-style XML over HTTP, its own field names (AccountNo, TxnRef, Amt) and numeric
 * result codes, and it refuses any payment above the bill (brief 2.4).
 */
class AquaCoAdapterTest {

    private static final String ENVELOPE = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\"><soap:Body>%s"
            + "</soap:Body></soap:Envelope>";

    private static AquaCoAdapter adapter(String url) {
        return new AquaCoAdapter(HttpClient.newHttpClient(), url, Duration.ofSeconds(5));
    }

    private static String soap(String inner) {
        return String.format(ENVELOPE, inner);
    }

    private static BillerPaymentRequest payment(String reference, String amount) {
        return new BillerPaymentRequest(reference, BillerCode.AQUACO, Map.of("accountNumber", "5001"),
                new Money(new BigDecimal(amount)));
    }

    // ---- AquaCo XML request / response ----

    @Test
    void inquirySendsSoapXmlWithAquaCosFieldNamesAndReadsTheDueAmount() throws Exception {
        try (StubBiller aquaCo = new StubBiller().answer(200, soap("<BillInquiryResult><ResultCode>0</ResultCode>"
                + "<ResultDesc>Success</ResultDesc><AccountNo>5001</AccountNo><DueAmt>210.00</DueAmt>"
                + "</BillInquiryResult>"))) {

            InquiryResult result = adapter(aquaCo.url())
                    .inquire(new InquiryRequest(BillerCode.AQUACO, Map.of("accountNumber", "5001")));

            assertTrue(result.found());
            assertEquals(new Money(new BigDecimal("210.00")), result.amountDue());
            StubBiller.Received sent = aquaCo.last();
            assertEquals("POST", sent.method());
            assertEquals("/AquaService", sent.path());
            assertTrue(sent.contentType().startsWith("text/xml"), sent.contentType());
            assertTrue(sent.body().contains("<soap:Body><BillInquiry><AccountNo>5001</AccountNo></BillInquiry>"),
                    sent.body());
        }
    }

    @Test
    void paymentSendsTxnRefAccountAndAmountAndReadsAquaRef() throws Exception {
        try (StubBiller aquaCo = new StubBiller().answer(200, soap("<PayBillResult><ResultCode>0</ResultCode>"
                + "<ResultDesc>Success</ResultDesc><TxnRef>PL-11</TxnRef><AquaRef>AQ70001</AquaRef></PayBillResult>"))) {

            BillerResult result = adapter(aquaCo.url()).pay(payment("PL-11", "210.00"));

            assertEquals(BillerStatus.SUCCESS, result.status());
            assertEquals("AQ70001", result.billerReference());
            assertTrue(aquaCo.last().body().contains(
                    "<PayBill><TxnRef>PL-11</TxnRef><AccountNo>5001</AccountNo><Amt>210.00</Amt></PayBill>"),
                    aquaCo.last().body());
        }
    }

    @Test
    void valuesAreEscapedInTheXml() throws Exception {
        try (StubBiller aquaCo = new StubBiller().answer(200, soap("<BillInquiryResult><ResultCode>101</ResultCode>"
                + "</BillInquiryResult>"))) {

            adapter(aquaCo.url()).inquire(new InquiryRequest(BillerCode.AQUACO, Map.of("accountNumber", "5<1&")));

            assertTrue(aquaCo.last().body().contains("<AccountNo>5&lt;1&amp;</AccountNo>"), aquaCo.last().body());
        }
    }

    // ---- AquaCo error mapping ----

    @Test
    void aquaCoResultCodesMapToOneFailureReasonEach() throws Exception {
        Map<String, FailureReason> expected = Map.of(
                "101", FailureReason.INVALID_ACCOUNT,
                "205", FailureReason.AMOUNT_EXCEEDS_BILL,
                "301", FailureReason.BILL_ALREADY_PAID,
                "500", FailureReason.BILLER_UNAVAILABLE,
                "999", FailureReason.UNKNOWN_ERROR);
        for (Map.Entry<String, FailureReason> e : expected.entrySet()) {
            try (StubBiller aquaCo = new StubBiller().answer(200, soap("<PayBillResult><ResultCode>" + e.getKey()
                    + "</ResultCode><ResultDesc>x</ResultDesc><TxnRef>PL-1</TxnRef></PayBillResult>"))) {

                BillerResult result = adapter(aquaCo.url()).pay(payment("PL-1", "250.00"));

                assertEquals(BillerStatus.FAILED, result.status(), e.getKey());
                assertEquals(e.getValue(), result.reason(), e.getKey());
                assertEquals(e.getKey(), result.rawCode());
            }
        }
    }

    @Test
    void unknownAccountOnInquiryIsInvalidAccount() throws Exception {
        try (StubBiller aquaCo = new StubBiller().answer(200, soap("<BillInquiryResult><ResultCode>101</ResultCode>"
                + "<ResultDesc>Invalid account number</ResultDesc></BillInquiryResult>"))) {

            InquiryResult result = adapter(aquaCo.url())
                    .inquire(new InquiryRequest(BillerCode.AQUACO, Map.of("accountNumber", "9")));

            assertFalse(result.found());
            assertEquals(FailureReason.INVALID_ACCOUNT, result.reason());
            assertEquals("101", result.rawCode());
        }
    }

    @Test
    void unreadableAnswerToAPaymentIsUnknownNotAFailure() throws Exception {
        try (StubBiller aquaCo = new StubBiller().answer(200, "<html>proxy error</html")) {

            assertEquals(BillerStatus.TIMEOUT, adapter(aquaCo.url()).pay(payment("PL-2", "10.00")).status());
        }
    }

    // ---- status re-query ----

    @Test
    void reQueryReadsTheTransactionState() throws Exception {
        try (StubBiller aquaCo = new StubBiller().answer(200, soap("<TxnStatusResult><ResultCode>0</ResultCode>"
                + "<TxnRef>PL-11</TxnRef><TxnState>FAILED</TxnState><ErrorCode>205</ErrorCode></TxnStatusResult>"))) {

            BillerResult result = adapter(aquaCo.url()).queryStatus("PL-11");

            assertEquals(BillerStatus.FAILED, result.status());
            assertEquals(FailureReason.AMOUNT_EXCEEDS_BILL, result.reason());
            assertTrue(aquaCo.last().body().contains("<TxnStatus><TxnRef>PL-11</TxnRef></TxnStatus>"));
        }
    }

    @Test
    void reQueryOfAnUnknownTransactionKeepsWaiting() throws Exception {
        try (StubBiller aquaCo = new StubBiller().answer(200, soap("<TxnStatusResult><ResultCode>404</ResultCode>"
                + "<TxnRef>PL-404</TxnRef></TxnStatusResult>"))) {

            assertEquals(BillerStatus.PENDING, adapter(aquaCo.url()).queryStatus("PL-404").status());
        }
    }

    @Test
    void codeIsAquaCo() {
        assertEquals(BillerCode.AQUACO, adapter("http://unused").code());
    }
}
