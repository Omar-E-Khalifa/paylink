package com.uni.paylink.integration.service;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.uni.paylink.integration.dto.BillerCode;
import com.uni.paylink.integration.dto.BillerPaymentRequest;
import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.dto.InquiryRequest;
import com.uni.paylink.integration.dto.InquiryResult;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Factory over the adapters (US-18): one adapter per code, found by code. */
class BillerAdapterRegistryTest {

    private record FakeAdapter(BillerCode code) implements BillerAdapter {
        @Override
        public InquiryResult inquire(InquiryRequest request) {
            return null;
        }

        @Override
        public BillerResult pay(BillerPaymentRequest request) {
            return null;
        }

        @Override
        public BillerResult queryStatus(String paymentReference) {
            return null;
        }
    }

    @Test
    void findsTheAdapterForACode() {
        BillerAdapter electroCo = new FakeAdapter(BillerCode.ELECTROCO);
        BillerAdapter aquaCo = new FakeAdapter(BillerCode.AQUACO);

        BillerAdapterRegistry registry = new BillerAdapterRegistry(List.of(electroCo, aquaCo));

        assertSame(aquaCo, registry.get(BillerCode.AQUACO));
        assertSame(electroCo, registry.get(BillerCode.ELECTROCO));
    }

    @Test
    void aBillerWithoutAnAdapterIsUnsupported() {
        BillerAdapterRegistry registry = new BillerAdapterRegistry(List.of(new FakeAdapter(BillerCode.ELECTROCO)));

        assertThrows(UnsupportedBillerException.class, () -> registry.get(BillerCode.NETCO));
    }

    @Test
    void twoAdaptersForOneCodeAreRefusedAtStartup() {
        List<BillerAdapter> twice = List.of(new FakeAdapter(BillerCode.AQUACO), new FakeAdapter(BillerCode.AQUACO));

        assertThrows(IllegalStateException.class, () -> new BillerAdapterRegistry(twice));
    }
}
