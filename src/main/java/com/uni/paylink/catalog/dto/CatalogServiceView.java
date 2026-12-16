package com.uni.paylink.catalog.dto;

import com.uni.paylink.Money;
import java.util.List;
import java.util.UUID;

/**
 * A catalog service as administrators see it (US-08): its own {@code active} flag, separate from
 * the biller's flag, plus its amount range and fields. Customers only receive active services.
 */
public record CatalogServiceView(
        UUID id,
        UUID billerId,
        String billerCode,
        String billerName,
        String code,
        String name,
        Money minAmount,
        Money maxAmount,
        boolean active,
        List<ServiceFieldView> fields) {

    public CatalogServiceView {
        fields = List.copyOf(fields);
    }
}
