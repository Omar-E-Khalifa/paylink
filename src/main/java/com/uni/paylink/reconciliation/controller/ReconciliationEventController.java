package com.uni.paylink.reconciliation.controller;

import com.uni.paylink.reconciliation.dto.ReconciliationPaymentEventView;
import com.uni.paylink.reconciliation.service.ReconciliationEventService;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin view of payment outcomes consumed by the reconciliation module from RabbitMQ (ADR-0004).
 */
@RestController
@RequestMapping("/api/admin/reconciliation/events")
@PreAuthorize("hasRole('ADMIN')")
public class ReconciliationEventController {

    private final ReconciliationEventService events;

    public ReconciliationEventController(ReconciliationEventService events) {
        this.events = events;
    }

    @GetMapping
    public List<ReconciliationPaymentEventView> list(
            @RequestParam(required = false) String billerCode) {
        return events.list(billerCode);
    }
}
