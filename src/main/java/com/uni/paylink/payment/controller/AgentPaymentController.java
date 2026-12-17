package com.uni.paylink.payment.controller;

import com.uni.paylink.payment.dto.AgentPayRequest;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Agent pays a customer's bill at the shop (FR-17, US-20). The agent is the token's user. */
@RestController
@RequestMapping("/api/agents/payments")
@Tag(name = "Agent payments", description = "Bills paid by an agent from the customer's wallet")
@PreAuthorize("hasRole('AGENT')")
public class AgentPaymentController {

    private final PaymentService payments;

    public AgentPaymentController(PaymentService payments) {
        this.payments = payments;
    }

    @PostMapping
    @Operation(summary = "Pay from the customer's wallet with the customer's confirmation code; "
            + "the agent earns 40% of the fee when it completes")
    public PaymentView pay(@Valid @RequestBody AgentPayRequest request, Authentication authentication) {
        return payments.payAsAgent(CurrentUser.id(authentication), request);
    }

    @GetMapping("/{reference}")
    @Operation(summary = "A payment I made as an agent, by reference")
    public PaymentView mine(@PathVariable String reference, Authentication authentication) {
        return payments.findForAgent(CurrentUser.id(authentication), reference);
    }
}
