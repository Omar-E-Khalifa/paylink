package com.uni.paylink.catalog.controller;

import com.uni.paylink.catalog.dto.BillerView;
import com.uni.paylink.catalog.dto.CatalogServiceView;
import com.uni.paylink.catalog.dto.CreateBillerRequest;
import com.uni.paylink.catalog.dto.CreateBillerServiceRequest;
import com.uni.paylink.catalog.dto.UpdateBillerRequest;
import com.uni.paylink.catalog.dto.UpdateBillerServiceRequest;
import com.uni.paylink.catalog.service.CatalogAdminService;
import com.uni.paylink.web.CurrentUser;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Catalog administration (US-08): add, edit and disable billers and services. The route is
 * admin-only and every change is audited with the JWT actor.
 */
@RestController
@RequestMapping("/api/admin/billers")
@PreAuthorize("hasRole('ADMIN')")
public class AdminCatalogController {

    private final CatalogAdminService catalog;

    public AdminCatalogController(CatalogAdminService catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    public List<BillerView> billers() {
        return catalog.allBillers();
    }

    @GetMapping("/{billerId}")
    public BillerView biller(@PathVariable UUID billerId) {
        return catalog.biller(billerId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BillerView create(@Valid @RequestBody CreateBillerRequest request,
            Authentication authentication) {
        return catalog.createBiller(request, CurrentUser.id(authentication));
    }

    @PutMapping("/{billerId}")
    public BillerView update(@PathVariable UUID billerId,
            @Valid @RequestBody UpdateBillerRequest request, Authentication authentication) {
        return catalog.updateBiller(billerId, request, CurrentUser.id(authentication));
    }

    @PostMapping("/{billerId}/disable")
    public BillerView disable(@PathVariable UUID billerId, Authentication authentication) {
        return catalog.disableBiller(billerId, CurrentUser.id(authentication));
    }

    @PostMapping("/{billerId}/enable")
    public BillerView enable(@PathVariable UUID billerId, Authentication authentication) {
        return catalog.enableBiller(billerId, CurrentUser.id(authentication));
    }

    @PostMapping("/{billerId}/services")
    @ResponseStatus(HttpStatus.CREATED)
    public CatalogServiceView addService(@PathVariable UUID billerId,
            @Valid @RequestBody CreateBillerServiceRequest request,
            Authentication authentication) {
        return catalog.createService(billerId, request, CurrentUser.id(authentication));
    }

    @PutMapping("/{billerId}/services/{serviceId}")
    public CatalogServiceView updateService(@PathVariable UUID billerId,
            @PathVariable UUID serviceId,
            @Valid @RequestBody UpdateBillerServiceRequest request,
            Authentication authentication) {
        return catalog.updateService(billerId, serviceId, request,
                CurrentUser.id(authentication));
    }

    @PostMapping("/{billerId}/services/{serviceId}/disable")
    public CatalogServiceView disableService(@PathVariable UUID billerId,
            @PathVariable UUID serviceId, Authentication authentication) {
        return catalog.disableService(billerId, serviceId, CurrentUser.id(authentication));
    }

    @PostMapping("/{billerId}/services/{serviceId}/enable")
    public CatalogServiceView enableService(@PathVariable UUID billerId,
            @PathVariable UUID serviceId, Authentication authentication) {
        return catalog.enableService(billerId, serviceId, CurrentUser.id(authentication));
    }
}
