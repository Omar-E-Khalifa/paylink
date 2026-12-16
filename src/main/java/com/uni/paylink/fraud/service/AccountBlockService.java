package com.uni.paylink.fraud.service;

import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.fraud.dto.AccountBlockView;
import com.uni.paylink.fraud.entity.AccountBlock;
import com.uni.paylink.fraud.exception.AccountAlreadyBlockedException;
import com.uni.paylink.fraud.exception.AccountNotBlockedException;
import com.uni.paylink.fraud.exception.InvalidAccountBlockException;
import com.uni.paylink.fraud.repository.AccountBlockRepository;
import com.uni.paylink.platform.service.AuditService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * US-27: support/admin blocks and unblocks a customer account. Every decision joins the
 * transaction of the audit row, so a block cannot exist without saying who did it.
 */
@Service
@Transactional(readOnly = true)
public class AccountBlockService {

    private final AccountBlockRepository blocks;
    private final AccountService accounts;
    private final AuditService audit;
    private final Clock clock;

    public AccountBlockService(AccountBlockRepository blocks, AccountService accounts,
            AuditService audit, Clock clock) {
        this.blocks = Objects.requireNonNull(blocks, "blocks");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.audit = Objects.requireNonNull(audit, "audit");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Places an indefinite support block after checking that the target is a customer. */
    @Transactional
    public AccountBlockView block(UUID userId, String reason, UUID actorId) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(actorId, "actorId");
        String trimmedReason = requireReason(reason);
        UserView target = accounts.me(userId);
        if (!"CUSTOMER".equals(target.userType())) {
            throw new InvalidAccountBlockException("Only customer accounts can be blocked");
        }
        Instant now = Instant.now(clock);
        if (!blocks.findActive(userId, now).isEmpty()) {
            throw new AccountAlreadyBlockedException(
                    "Account " + userId + " already has an active block");
        }
        AccountBlock block = AccountBlock.support(userId, trimmedReason, actorId, now);
        blocks.save(block);
        audit.record(actorId, "ACCOUNT_BLOCKED", "USER", userId.toString(), trimmedReason,
                Map.of("rule", AccountBlock.RULE_SUPPORT, "reason", trimmedReason,
                        "blockId", block.getId().toString()));
        return AccountBlockView.of(block);
    }

    /** Lifts every active block of the account, including a temporary velocity block. */
    @Transactional
    public List<AccountBlockView> unblock(UUID userId, UUID actorId) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(actorId, "actorId");
        Instant now = Instant.now(clock);
        List<AccountBlock> active = blocks.findActive(userId, now);
        if (active.isEmpty()) {
            throw new AccountNotBlockedException("Account " + userId + " is not blocked");
        }
        active.forEach(block -> block.lift(actorId, now));
        blocks.saveAll(active);
        audit.record(actorId, "ACCOUNT_UNBLOCKED", "USER", userId.toString(),
                "Account unblocked by support",
                Map.of("blocksLifted", active.size()));
        return active.stream().map(AccountBlockView::of).toList();
    }

    /** Active blocks of one account, newest first, for the support screen. */
    public List<AccountBlockView> activeBlocks(UUID userId) {
        Objects.requireNonNull(userId, "userId");
        accounts.me(userId);
        return blocks.findActive(userId, Instant.now(clock)).stream()
                .map(AccountBlockView::of)
                .toList();
    }

    private static String requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new InvalidAccountBlockException("A block reason is required");
        }
        return reason.trim();
    }
}
