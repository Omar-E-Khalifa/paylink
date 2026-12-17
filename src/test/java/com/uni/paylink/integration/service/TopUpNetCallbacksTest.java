package com.uni.paylink.integration.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.dto.BillerStatus;
import com.uni.paylink.integration.dto.FailureReason;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * TopUpNet callback (US-17): the JSON TopUpNet posts becomes a BillerResult for Payment
 * Processing. Ignoring a duplicate is Payment Processing's rule (once final, ignore and log),
 * so integration passes every delivery on unchanged.
 */
class TopUpNetCallbacksTest {

    private record Delivered(String reference, BillerResult result) {
    }

    private final List<Delivered> delivered = new ArrayList<>();
    private final TopUpNetCallbacks callbacks = new TopUpNetCallbacks(JsonMapper.builder().build());

    private void receive(String json) {
        callbacks.handle(json, (reference, result) -> delivered.add(new Delivered(reference, result)));
    }

    @Test
    void successCallbackCompletesThePaymentItNames() {
        receive("{\"clientRef\":\"PL-20\",\"txnId\":\"TN500001\",\"status\":\"SUCCESS\",\"errorCode\":null,\"value\":\"50.00\"}");

        assertEquals(1, delivered.size());
        assertEquals("PL-20", delivered.get(0).reference());
        assertEquals(BillerStatus.SUCCESS, delivered.get(0).result().status());
        assertEquals("TN500001", delivered.get(0).result().billerReference());
    }

    @Test
    void failedCallbackCarriesTheReason() {
        receive("{\"clientRef\":\"PL-22\",\"txnId\":\"TN500003\",\"status\":\"FAILED\",\"errorCode\":\"OPERATOR_REJECTED\",\"value\":\"30.00\"}");

        BillerResult result = delivered.get(0).result();
        assertEquals(BillerStatus.FAILED, result.status());
        assertEquals(FailureReason.BILLER_REFUSED, result.reason());
        assertEquals("OPERATOR_REJECTED", result.rawCode());
    }

    @Test
    void aSecondIdenticalCallbackIsPassedOnForPaymentToIgnore() {
        String success = "{\"clientRef\":\"PL-21\",\"txnId\":\"TN500002\",\"status\":\"SUCCESS\",\"errorCode\":null}";

        receive(success);
        receive(success);

        assertEquals(2, delivered.size());
        assertEquals(delivered.get(0), delivered.get(1));
    }

    @Test
    void callbackWithoutAReferenceOrWithAnUnknownStatusIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> receive("{\"txnId\":\"TN1\",\"status\":\"SUCCESS\"}"));
        assertThrows(IllegalArgumentException.class,
                () -> receive("{\"clientRef\":\"PL-1\",\"txnId\":\"TN1\",\"status\":\"MAYBE\"}"));
        assertThrows(IllegalArgumentException.class, () -> receive("not json"));
        assertEquals(0, delivered.size());
    }
}
