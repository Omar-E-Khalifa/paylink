package com.uni.paylink.accounts.controller;

import com.uni.paylink.accounts.dto.LoginRequest;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.web.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Registration, login and self-service of the logged-in customer (US-01).
 *
 * <p>Thin adapter only: every rule lives in {@link AccountService}. The login endpoint will also
 * return the JWT once the security module issues tokens (Sprint 1, security owner).
 */
@RestController
@RequestMapping("/auth")
public class AccountController {

    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserView register(@Valid @RequestBody RegisterRequest request) {
        return accounts.register(request);
    }

    @PostMapping("/login")
    public UserView login(@Valid @RequestBody LoginRequest request) {
        return accounts.login(request);
    }

    @GetMapping("/me")
    public UserView me(Authentication authentication) {
        return accounts.me(CurrentUser.id(authentication));
    }

    /** BASIC is granted at registration; this is the upgrade to VERIFIED. */
    @PostMapping("/me/verification")
    public UserView upgrade(Authentication authentication) {
        return accounts.upgradeToVerified(CurrentUser.id(authentication));
    }
}
