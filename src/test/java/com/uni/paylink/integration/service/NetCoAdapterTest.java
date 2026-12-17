package com.uni.paylink.integration.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uni.paylink.Money;
import com.uni.paylink.integration.dto.BillerCode;
import com.uni.paylink.integration.dto.BillerPaymentRequest;
import com.uni.paylink.integration.dto.BillerStatus;
import com.uni.paylink.integration.dto.InquiryRequest;
import com.uni.paylink.integration.dto.InquiryResult;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * HC-08: a fourth biller is one adapter class and one property. The registry serves it next to
 * the others with no change to the registry or to any other module.
 */
class NetCoAdapterTest {

    private final NetCoAdapter netCo = new NetCoAdapter();

    @Test
    void theRegistryServesTheFourthBillerNextToTheOthers() {
        HttpClient http = HttpClient.newHttpClient();
        BillerAdapterRegistry registry = new BillerAdapterRegistry(List.of(
                new AquaCoAdapter(http, "http://unused", Duration.ofSeconds(1)),
                new TopUpNetAdapter(http, JsonMapper.builder().build(), "http://unused", Duration.ofSeconds(1),
                        "http://unused/callback"),
                netCo));

        assertSame(netCo, registry.get(BillerCode.NETCO));
        assertEquals(BillerCode.AQUACO, registry.get(BillerCode.AQUACO).code());
    }

    @Test
    void thereIsNoLiveInquirySoTheCustomerEntersTheAmount() {
        InquiryResult result = netCo.inquire(new InquiryRequest(BillerCode.NETCO, Map.of("accountNumber", "N-1")));

        assertTrue(result.found());
        assertNull(result.amountDue());
    }

    @Test
    void aPaymentIsQueuedForTheDailyBatchSoTheMoneyStaysHeld() {
        BillerPaymentRequest request = new BillerPaymentRequest("PL-N1", BillerCode.NETCO,
                Map.of("accountNumber", "N-1"), new Money(new BigDecimal("120.00")));

        assertEquals(BillerStatus.PENDING, netCo.pay(request).status());
        assertEquals(BillerStatus.PENDING, netCo.queryStatus("PL-N1").status());
    }
}
