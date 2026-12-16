package com.uni.paylink.payment.controller;

import com.uni.paylink.payment.dto.PaymentDetailsView;
import com.uni.paylink.payment.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Support search by payment reference (US-15, FR-20). */
@RestController
@RequestMapping("/api/support/payments")
@Tag(name = "Support", description = "Payment search for support staff")
@PreAuthorize("hasAnyRole('SUPPORT','ADMIN')")
public class SupportPaymentController {

    private final PaymentService payments;

    public SupportPaymentController(PaymentService payments) {
        this.payments = payments;
    }

    @GetMapping("/{reference}")
    @Operation(summary = "A payment with every state change, its biller reference and its ledger entries")
    public PaymentDetailsView find(@PathVariable String reference) {
        return payments.findForSupport(reference);
    }
}
