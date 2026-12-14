package com.uni.paylink.wallet.controller;

import com.uni.paylink.Money;
import com.uni.paylink.wallet.dto.LedgerEntryView;
import com.uni.paylink.wallet.dto.TopUpRequest;
import com.uni.paylink.wallet.dto.WalletBalance;
import com.uni.paylink.wallet.dto.WalletView;
import com.uni.paylink.wallet.service.WalletService;
import com.uni.paylink.web.CurrentUser;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The customer's own wallet (US-02, US-03, US-04).
 *
 * <p>There is no wallet id in any path: it is always derived from the logged-in principal, so one
 * customer can never read or top up another customer's wallet.
 */
@RestController
@RequestMapping("/api/wallets/me")
public class WalletController {

    private final WalletService walletService;

    public WalletController(WalletService walletService) {
        this.walletService = walletService;
    }

    @GetMapping
    public WalletView wallet(Authentication authentication) {
        UUID walletId = walletId(authentication);
        WalletBalance balance = walletService.getBalance(walletId);
        return new WalletView(walletId, balance.available(), balance.held());
    }

    @GetMapping("/balance")
    public WalletBalance balance(Authentication authentication) {
        return walletService.getBalance(walletId(authentication));
    }

    @GetMapping("/transactions")
    public List<LedgerEntryView> transactions(Authentication authentication) {
        return walletService.getTransactionHistory(walletId(authentication));
    }

    /**
     * Simulated top-up: the PSP confirmation arrives in Sprint 2. The client sends the reference
     * and it is stored verbatim, so retrying the request credits once (idempotency); the reference
     * index is per wallet (V2.1).
     */
    @PostMapping("/top-ups")
    public WalletBalance topUp(@Valid @RequestBody TopUpRequest request, Authentication authentication) {
        UUID walletId = walletId(authentication);
        UUID userId = CurrentUser.id(authentication);
        String reason = request.reason() == null || request.reason().isBlank()
                ? "Card top-up (simulated)" : request.reason();
        walletService.topUp(walletId, new Money(request.amount()), request.reference(),
                reason, userId);
        return walletService.getBalance(walletId);
    }

    private UUID walletId(Authentication authentication) {
        return walletService.getWalletId(CurrentUser.id(authentication));
    }
}
