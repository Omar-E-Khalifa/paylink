package com.uni.paylink.accounts.service;

import com.uni.paylink.UserType;
import com.uni.paylink.accounts.dto.LoginRequest;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.entity.User;
import com.uni.paylink.accounts.enums.UserStatus;
import com.uni.paylink.accounts.repository.UserRepository;
import com.uni.paylink.platform.service.AuditService;
import com.uni.paylink.wallet.service.WalletService;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registration, login, verification and role management (Sprint 1, Member 1).
 *
 * <p>Registration creates the wallet in the same transaction: the two tables live in one database,
 * so a half-registered user with no wallet would be a bug, not a distributed-systems problem.
 * Accounts calls the wallet only through its published {@code service} port (ADR-0002).
 */
@Service
public class AccountService {

    private final UserRepository users;
    private final WalletService wallets;
    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;

    public AccountService(UserRepository users, WalletService wallets, PasswordEncoder passwordEncoder,
            AuditService audit) {
        this.users = users;
        this.wallets = wallets;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
    }

    /** US-01. Creates the customer (BASIC verification) and its wallet. Self-service, not audited. */
    @Transactional
    public UserView register(RegisterRequest request) {
        return create(request, UserType.CUSTOMER);
    }

    /**
     * Role management: an administrator creates an agent, support or admin identity.
     *
     * <p>Roles are assigned here and never changed afterwards: {@code users.user_type} is part of
     * the wallet foreign key, so promoting an account would cascade through every referencing row.
     * The brief has no promote/demote operation, so role management is who exists with which role.
     *
     * <p>This is an administrative action, so it appends an audit row (US-26) in the same
     * transaction: either the identity exists and the row says who created it, or neither exists.
     *
     * @param actorId the administrator performing the action
     */
    @Transactional
    public UserView createAccount(RegisterRequest request, UserType userType, UUID actorId) {
        Objects.requireNonNull(actorId, "actorId");
        UserView created = create(request, userType);
        audit.record(actorId, "ACCOUNT_CREATED", "USER", created.id().toString(),
                "Identity created by an administrator",
                Map.of("userType", userType.name(), "email", created.email()));
        return created;
    }

    private UserView create(RegisterRequest request, UserType userType) {
        if (userType == UserType.SYSTEM) {
            throw new IllegalArgumentException("The SYSTEM account is seeded by V2.1, not created here");
        }
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (users.existsByEmailIgnoreCase(email)) {
            throw new EmailAlreadyUsedException(email);
        }
        String phone = normalizePhone(request.phone());
        if (phone != null && users.existsByPhone(phone)) {
            throw new PhoneAlreadyUsedException(phone);
        }

        User user = User.create(userType, request.fullName().trim(), email, phone,
                passwordEncoder.encode(request.password()));
        users.save(user);

        // Same transaction: a customer or agent without a wallet is not a valid state (US-01).
        if (userType == UserType.CUSTOMER || userType == UserType.AGENT) {
            wallets.createWallet(user.getId(), userType);
        }
        return UserView.of(user);
    }

    /** Returns the account on success; a wrong password and a blocked account look the same. */
    @Transactional(readOnly = true)
    public UserView login(LoginRequest request) {
        User user = users.findByEmailIgnoreCase(request.email().trim())
                .orElseThrow(InvalidCredentialsException::new);
        if (user.getStatus() != UserStatus.ACTIVE
                || user.getPasswordHash() == null
                || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
        return UserView.of(user);
    }

    @Transactional(readOnly = true)
    public UserView me(UUID userId) {
        return UserView.of(load(userId));
    }

    /** BASIC is granted at registration (the column is mandatory for customers), this is the next step. */
    @Transactional
    public UserView approveVerification(UUID userId, UUID actorId) {
        Objects.requireNonNull(actorId, "actorId");
        User user = load(userId);
        if (user.getUserType() != UserType.CUSTOMER) {
            throw new UpgradeNotAllowedException(userId);
        }
        String from = user.getVerificationLevel() == null
                ? "NONE" : user.getVerificationLevel().name();
        user.upgradeToVerified();
        audit.record(actorId, "ACCOUNT_VERIFIED", "USER", userId.toString(),
                "Customer verification approved by an administrator",
                Map.of("from", from, "to", "VERIFIED"));
        return UserView.of(user);
    }

    /** Role management: who has which role. Roles are assigned at creation, never changed. */
    @Transactional(readOnly = true)
    public List<UserView> accounts(UserType userType) {
        List<User> found = userType == null ? users.findAll() : users.findAllByUserType(userType);
        return found.stream().map(UserView::of).toList();
    }

    private User load(UUID userId) {
        return users.findById(userId).orElseThrow(() -> new AccountNotFoundException(userId));
    }

    private static String normalizePhone(String phone) {
        if (phone == null) {
            return null;
        }
        String trimmed = phone.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
