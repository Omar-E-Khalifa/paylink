package com.uni.paylink.integration.service;

import com.uni.paylink.integration.dto.BillerCode;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Factory: finds the adapter by code. Spring injects every BillerAdapter bean, so adding a biller
 * is a new adapter class plus configuration and nothing else changes (US-18, NFR-04).
 */
@Component
public class BillerAdapterRegistry {

    private final Map<BillerCode, BillerAdapter> adapters = new EnumMap<>(BillerCode.class);

    public BillerAdapterRegistry(List<BillerAdapter> all) {
        for (BillerAdapter adapter : all) {
            BillerAdapter previous = adapters.putIfAbsent(adapter.code(), adapter);
            if (previous != null) {
                throw new IllegalStateException("Two adapters for biller " + adapter.code() + ": "
                        + previous.getClass().getSimpleName() + " and " + adapter.getClass().getSimpleName());
            }
        }
    }

    public BillerAdapter get(BillerCode code) {
        BillerAdapter adapter = adapters.get(code);
        if (adapter == null) {
            throw new UnsupportedBillerException(code);
        }
        return adapter;
    }
}
