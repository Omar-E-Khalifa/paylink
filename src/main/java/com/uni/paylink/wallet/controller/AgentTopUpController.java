package com.uni.paylink.wallet.controller;

import com.uni.paylink.Money;
import com.uni.paylink.wallet.dto.AgentTopUpRequest;
import com.uni.paylink.wallet.dto.WalletBalance;
import com.uni.paylink.wallet.dto.WalletView;
import com.uni.paylink.wallet.service.WalletService;
import com.uni.paylink.web.CurrentUser;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Cash top-up performed by an agent (US-04).
 *
 * <p>The agent is the authenticated principal, so {@code created_by} on the ledger entry is the
 * agent, not the customer: the cash is traceable to whoever took it. The endpoint is behind the
 * AGENT role; until the JWT filter maps {@code users.user_type} to authorities it is protected by
 * the same authentication as every other endpoint.
 */
@RestController
@RequestMapping("/agents/top-ups")
public class AgentTopUpController {

    private final WalletService walletService;

    public AgentTopUpController(WalletService walletService) {
        this.walletService = walletService;
    }

    @PostMapping
    @PreAuthorize("hasRole('AGENT')")
    public WalletView topUp(@Valid @RequestBody AgentTopUpRequest request,
            Authentication authentication) {
        UUID agentId = CurrentUser.id(authentication);
        String reason = request.reason() == null || request.reason().isBlank()
                ? "Agent cash top-up" : request.reason();
        walletService.topUpAsAgent(request.customerId(), new Money(request.amount()),
                "AGENT-" + UUID.randomUUID(), reason, agentId);
        UUID walletId = walletService.getWalletId(request.customerId());
        WalletBalance balance = walletService.getBalance(walletId);
        return new WalletView(walletId, balance.available(), balance.held());
    }
}
