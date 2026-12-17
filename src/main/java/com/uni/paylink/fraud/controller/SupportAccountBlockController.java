package com.uni.paylink.fraud.controller;

import com.uni.paylink.fraud.dto.AccountBlockView;
import com.uni.paylink.fraud.dto.BlockAccountRequest;
import com.uni.paylink.fraud.service.AccountBlockService;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * US-27: support employees (and administrators) block or unblock a customer account. The actor
 * comes from the JWT principal and is saved on the audit row.
 */
@RestController
@RequestMapping("/api/support/accounts/{userId}")
@PreAuthorize("hasAnyRole('SUPPORT','ADMIN')")
public class SupportAccountBlockController {

    private final AccountBlockService blocks;

    public SupportAccountBlockController(AccountBlockService blocks) {
        this.blocks = blocks;
    }

    @PostMapping("/block")
    @ResponseStatus(HttpStatus.CREATED)
    public AccountBlockView block(@PathVariable UUID userId,
            @Valid @RequestBody BlockAccountRequest request, Authentication authentication) {
        return blocks.block(userId, request.reason(), CurrentUser.id(authentication));
    }

    @PostMapping("/unblock")
    public List<AccountBlockView> unblock(@PathVariable UUID userId,
            Authentication authentication) {
        return blocks.unblock(userId, CurrentUser.id(authentication));
    }

    @GetMapping("/blocks")
    public List<AccountBlockView> blocks(@PathVariable UUID userId) {
        return blocks.activeBlocks(userId);
    }
}
