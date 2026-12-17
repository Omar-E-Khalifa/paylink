package com.uni.paylink.catalog.service;

import com.uni.paylink.catalog.dto.BillerServiceView;
import java.util.Optional;
import java.util.UUID;

/**
 * Read port of the Biller Catalog for Payment Processing (ADR-0003: other modules read a table
 * through its owner's service). Disabled services are returned too, with {@code active = false},
 * so old payments to them stay readable (US-08); the caller refuses new payments to them.
 */
public interface BillerCatalog {

    Optional<BillerServiceView> findService(UUID serviceId);
}
