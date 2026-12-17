package com.uni.paylink.catalog.controller;

import com.uni.paylink.catalog.dto.BillerServiceView;
import com.uni.paylink.catalog.dto.ServiceFieldView;
import com.uni.paylink.catalog.service.CatalogBrowsingService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Customer-facing catalog reads (US-06, US-07). Requires authentication like every non-auth
 * route; only active billers and services are returned, grouped by service type.
 */
@RestController
@RequestMapping("/api/catalog")
public class CatalogController {

    private final CatalogBrowsingService catalog;

    public CatalogController(CatalogBrowsingService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/services")
    public Map<String, List<BillerServiceView>> services() {
        return catalog.browse();
    }

    @GetMapping("/services/{serviceId}")
    public BillerServiceView service(@PathVariable UUID serviceId) {
        return catalog.service(serviceId);
    }

    @GetMapping("/services/{serviceId}/fields")
    public List<ServiceFieldView> fields(@PathVariable UUID serviceId) {
        return catalog.fields(serviceId);
    }
}
