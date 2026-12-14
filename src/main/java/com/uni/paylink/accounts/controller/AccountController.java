package com.uni.paylink.accounts.controller;

import com.uni.paylink.accounts.dto.LoginRequest;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.web.CurrentUser;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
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
 * <p>Thin adapter only: every rule lives in {@link AccountService}. {@code /api/auth/**} is the
 * public surface; {@code /api/accounts/me} sits outside it so the self-service read still requires
 * a Bearer token. Customer verification is an administrative decision and lives in
 * {@link AdminAccountController}.
 */
@RestController
@RequestMapping("/api")
public class AccountController {

    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    @SecurityRequirements
    public UserView register(@Valid @RequestBody RegisterRequest request) {
        return accounts.register(request);
    }

    @PostMapping("/auth/login")
    @SecurityRequirements
    public UserView login(@Valid @RequestBody LoginRequest request) {
        return accounts.login(request);
    }

    @GetMapping("/accounts/me")
    public UserView me(Authentication authentication) {
        return accounts.me(CurrentUser.id(authentication));
    }
}
