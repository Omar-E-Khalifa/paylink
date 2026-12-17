package com.uni.paylink.payment.controller;

import com.uni.paylink.payment.dto.AgentCodeView;
import com.uni.paylink.payment.dto.BillInquiryRequest;
import com.uni.paylink.payment.dto.BillQuote;
import com.uni.paylink.payment.dto.PayBillRequest;
import com.uni.paylink.payment.dto.PaymentView;
import com.uni.paylink.payment.service.PaymentService;
import com.uni.paylink.web.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Customer payment endpoints (US-09 to US-12). The customer is always the token's user; a request
 * never names whose wallet to use (NFR-08).
 */
@RestController
@RequestMapping("/api/payments")
@Tag(name = "Payments", description = "Bill inquiry and payment from the wallet")
@PreAuthorize("hasRole('CUSTOMER')")
public class PaymentController {

    private final PaymentService payments;

    public PaymentController(PaymentService payments) {
        this.payments = payments;
    }

    @PostMapping("/inquiry")
    @Operation(summary = "Bill amount, fee and total before paying (US-09); creates nothing")
    public BillQuote inquire(@Valid @RequestBody BillInquiryRequest request, Authentication authentication) {
        return payments.inquire(CurrentUser.id(authentication), request);
    }

    @PostMapping
    @Operation(summary = "Pay a bill from the wallet (US-10). Repeating the Idempotency-Key returns "
            + "the first result without a second charge (US-11)")
    public PaymentView pay(@RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody PayBillRequest request, Authentication authentication) {
        return payments.pay(CurrentUser.id(authentication), idempotencyKey, request);
    }

    @PostMapping("/agent-codes")
    @Operation(summary = "A 6-digit code that lets an agent pay this bill and amount from my wallet "
            + "(US-20); valid for 10 to 20 minutes")
    public AgentCodeView agentCode(@Valid @RequestBody PayBillRequest request, Authentication authentication) {
        return payments.issueAgentCode(CurrentUser.id(authentication), request);
    }

    @GetMapping("/{reference}")
    @Operation(summary = "One of my payments, by reference")
    public PaymentView mine(@PathVariable String reference, Authentication authentication) {
        return payments.findForCustomer(CurrentUser.id(authentication), reference);
    }
}
