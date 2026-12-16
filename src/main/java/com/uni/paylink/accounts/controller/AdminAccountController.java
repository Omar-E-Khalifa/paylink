package com.uni.paylink.accounts.controller;

import com.uni.paylink.UserType;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.service.AccountService;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Role management for administrators: who has which role, and who is verified.
 *
 * <p>Roles are assigned when an account is created and never changed (the wallet foreign key
 * depends on {@code user_type} being immutable). Verification is the one decision SUPPORT shares
 * with ADMIN: checking a customer's documents is a support task, so the verify endpoint overrides
 * the class-level admin-only rule. The filter chain has a matching matcher; without it the
 * {@code /api/admin/**} rule would answer 403 before method security runs.
 */
@RestController
@RequestMapping("/api/admin/accounts")
@PreAuthorize("hasRole('ADMIN')")
public class AdminAccountController {

    private final AccountService accounts;

    public AdminAccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public List<UserView> accounts(@RequestParam(required = false) UserType userType) {
        return accounts.accounts(userType);
    }

    /** Creates an agent, support or admin identity. Roles never change after this call. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public UserView create(@RequestParam UserType userType,
            @Valid @RequestBody RegisterRequest request, Authentication authentication) {
        return accounts.createAccount(request, userType, CurrentUser.id(authentication));
    }

    /** US-05: approves a customer's documents and moves BASIC to VERIFIED, audited (US-26). */
    @PostMapping("/{userId}/verify")
    @PreAuthorize("hasAnyRole('ADMIN','SUPPORT')")
    public UserView verify(@PathVariable UUID userId, Authentication authentication) {
        return accounts.approveVerification(userId, CurrentUser.id(authentication));
    }
}
