package com.uni.paylink.catalog.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A biller with all of its services for the admin screen (US-08), including disabled ones. */
public record BillerView(
        UUID id,
        String code,
        String name,
        boolean active,
        Instant createdAt,
        List<CatalogServiceView> services) {

    public BillerView {
        services = List.copyOf(services);
    }
}
