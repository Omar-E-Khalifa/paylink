package com.uni.paylink.integration.service;

import com.uni.paylink.integration.dto.BillerCode;
import com.uni.paylink.integration.exception.UnsupportedBillerException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Factory: finds the adapter by code. Add @Component and let Spring inject List<BillerAdapter>,
 * so adding a biller = a new adapter class + configuration, nothing else changes (US-18, NFR-05).
 */
public class BillerAdapterRegistry {

    private final Map<BillerCode, BillerAdapter> adapters = new EnumMap<>(BillerCode.class);

    public BillerAdapterRegistry(List<BillerAdapter> all) {
        for (BillerAdapter a : all) {
            adapters.put(a.code(), a);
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
