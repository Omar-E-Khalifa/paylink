package com.uni.paylink.reconciliation.controller;

import com.uni.paylink.reconciliation.dto.ReconciliationReport;
import com.uni.paylink.reconciliation.service.ReconciliationService;
import com.uni.paylink.web.CurrentUser;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin entry points for daily reconciliation (US-25, FR-26, HC-07). Finance posts the biller's
 * settlement CSV and receives the difference report; support can read the stored report later.
 */
@RestController
@RequestMapping("/api/admin/reconciliation/runs")
@PreAuthorize("hasRole('ADMIN')")
public class ReconciliationController {

    private final ReconciliationService reconciliation;

    public ReconciliationController(ReconciliationService reconciliation) {
        this.reconciliation = reconciliation;
    }

    @PostMapping(consumes = {"text/csv", "text/plain"})
    @ResponseStatus(HttpStatus.CREATED)
    public ReconciliationReport run(@RequestParam String billerCode,
            @RequestBody String settlementCsv, Authentication authentication) {
        return reconciliation.run(billerCode, settlementCsv, CurrentUser.id(authentication));
    }

    @GetMapping("/{runId}")
    public ReconciliationReport find(@PathVariable UUID runId) {
        return reconciliation.find(runId);
    }
}
