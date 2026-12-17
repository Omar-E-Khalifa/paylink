package com.uni.paylink.catalog.service;

import com.uni.paylink.catalog.dto.BillerServiceView;
import com.uni.paylink.catalog.dto.ServiceFieldView;
import com.uni.paylink.catalog.entity.Biller;
import com.uni.paylink.catalog.entity.BillerService;
import com.uni.paylink.catalog.entity.ServiceField;
import com.uni.paylink.catalog.exception.UnknownCatalogServiceException;
import com.uni.paylink.catalog.repository.BillerRepository;
import com.uni.paylink.catalog.repository.BillerServiceRepository;
import com.uni.paylink.catalog.repository.ServiceFieldRepository;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Customer-facing reads of the catalog (US-06, US-07): only active billers and services are
 * visible, grouped by service type, and disabled entries cannot receive new payments because
 * the read port reports them inactive or the public lookup rejects them.
 */
@Service
@Transactional(readOnly = true)
public class CatalogBrowsingService {

    private final BillerRepository billers;
    private final BillerServiceRepository services;
    private final ServiceFieldRepository fields;

    public CatalogBrowsingService(BillerRepository billers, BillerServiceRepository services,
            ServiceFieldRepository fields) {
        this.billers = Objects.requireNonNull(billers, "billers");
        this.services = Objects.requireNonNull(services, "services");
        this.fields = Objects.requireNonNull(fields, "fields");
    }

    /** Active services grouped by service type (electricity, water, mobile, internet). */
    public Map<String, List<BillerServiceView>> browse() {
        Map<String, List<BillerServiceView>> grouped = new TreeMap<>();
        for (Biller biller : billers.findAllByActiveTrueOrderByNameAsc()) {
            for (BillerService service
                    : services.findByBillerIdAndActiveTrueOrderByCodeAsc(biller.getId())) {
                List<ServiceField> serviceFields =
                        fields.findByServiceIdOrderByPositionAscNameAsc(service.getId());
                grouped.computeIfAbsent(service.getCode(), key -> new ArrayList<>())
                        .add(CatalogViews.activeService(biller, service, serviceFields));
            }
        }
        Map<String, List<BillerServiceView>> result = new LinkedHashMap<>();
        grouped.forEach((type, list) -> result.put(type, List.copyOf(list)));
        return Collections.unmodifiableMap(result);
    }

    /** One active service with its range and fields; disabled or unknown is not found. */
    public BillerServiceView service(UUID serviceId) {
        Objects.requireNonNull(serviceId, "serviceId");
        BillerService service = services.findById(serviceId)
                .orElseThrow(() -> notFound(serviceId));
        Biller biller = billers.findById(service.getBillerId())
                .orElseThrow(() -> notFound(serviceId));
        if (!biller.isActive() || !service.isActive()) {
            throw notFound(serviceId);
        }
        return CatalogViews.activeService(biller, service,
                fields.findByServiceIdOrderByPositionAscNameAsc(serviceId));
    }

    /** Required and optional input fields of one active service (US-07). */
    public List<ServiceFieldView> fields(UUID serviceId) {
        return service(serviceId).fields();
    }

    private static UnknownCatalogServiceException notFound(UUID serviceId) {
        return new UnknownCatalogServiceException(
                "Service " + serviceId + " was not found or is not available");
    }
}
