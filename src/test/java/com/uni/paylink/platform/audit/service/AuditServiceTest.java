package com.uni.paylink.platform.audit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uni.paylink.UserType;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.platform.audit.dto.AuditEntryView;
import com.uni.paylink.support.DatabaseTest;
import com.uni.paylink.wallet.service.WalletService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * US-26: every administrative action leaves a record of who did what, when and why, and the record
 * cannot be changed afterwards. The read side answers both "this entity's trail" and "what happened
 * recently".
 */
@Transactional
class AuditServiceTest extends DatabaseTest {

    @Autowired
    private AuditService audit;

    @Autowired
    private AccountService accounts;

    @Test
    void recordAppendsTheActorTheActionAndTheReason() {
        UserView admin = admin();

        UUID id = audit.record(admin.id(), "BILLER_CREATED", "BILLER", "electroco",
                "Onboarding the electricity biller", Map.of("displayName", "ElectroCo"));

        List<AuditEntryView> history = audit.history("BILLER", "electroco");
        assertEquals(1, history.size());
        AuditEntryView entry = history.get(0);
        assertEquals(id, entry.id());
        assertEquals(admin.id(), entry.actorId());
        assertEquals("BILLER_CREATED", entry.action());
        assertEquals("Onboarding the electricity biller", entry.reason());
        assertEquals("ElectroCo", entry.details().get("displayName"));
        assertNotNull(entry.createdAt(), "the database stamps the moment of the action");
    }

    @Test
    void creatingAnIdentityIsAuditedInTheSameTransaction() {
        UserView admin = admin();

        UserView agent = accounts.createAccount(request("Audited Agent"), UserType.AGENT,
                admin.id());

        List<AuditEntryView> trail = audit.history("USER", agent.id().toString());
        assertEquals(1, trail.size(), "one row for the one administrative action");
        assertEquals("ACCOUNT_CREATED", trail.get(0).action());
        assertEquals(admin.id(), trail.get(0).actorId(), "the administrator, not the new account");
        assertEquals("AGENT", trail.get(0).details().get("userType"));
    }

    @Test
    void theTrailIsScopedToTheEntityAndTheRecentViewSpansEntities() {
        UserView admin = admin();

        audit.record(admin.id(), "BILLER_CREATED", "BILLER", "electroco", "Onboarding", null);
        audit.record(admin.id(), "BILLER_DISABLED", "BILLER", "electroco", "Contract ended", null);
        audit.record(admin.id(), "USER_BLOCKED", "USER", "someone", "Fraud review", null);

        assertEquals(2, audit.history("BILLER", "electroco").size());
        assertTrue(audit.history("USER", "someone").size() == 1);
        assertTrue(audit.recent().stream()
                .anyMatch(entry -> "USER_BLOCKED".equals(entry.action())),
                "the auditor screen sees actions across entities");
    }

    @Test
    void detailsMayBeEmptyAndReadBackAsAnEmptyMap() {
        UserView admin = admin();

        audit.record(admin.id(), "SETTINGS_VIEWED", "SETTINGS", null, "Routine check", null);

        AuditEntryView entry = audit.recent().stream()
                .filter(found -> "SETTINGS_VIEWED".equals(found.action()))
                .findFirst()
                .orElseThrow();
        assertTrue(entry.details().isEmpty());
    }

    @Test
    void anIncompleteRecordIsRejectedAndNothingIsWritten() {
        UserView admin = admin();
        int before = audit.history("BILLER", "incomplete").size();

        assertThrows(IllegalArgumentException.class,
                () -> audit.record(admin.id(), " ", "BILLER", "incomplete", "reason", null));
        assertThrows(IllegalArgumentException.class,
                () -> audit.record(admin.id(), "BILLER_CREATED", "BILLER", "incomplete", " ", null));
        assertThrows(NullPointerException.class,
                () -> audit.record(null, "BILLER_CREATED", "BILLER", "incomplete", "reason", null));

        assertEquals(before, audit.history("BILLER", "incomplete").size());
    }

    private UserView admin() {
        return accounts.createAccount(new RegisterRequest("Audit Admin",
                "audit-admin-" + UUID.randomUUID() + "@example.com", phone(), "password123"),
                UserType.ADMIN, WalletService.SYSTEM_ACTOR_ID);
    }

    private static RegisterRequest request(String name) {
        return new RegisterRequest(name,
                name.toLowerCase().replace(" ", ".") + "-" + UUID.randomUUID() + "@example.com",
                phone(), "password123");
    }

    private static String phone() {
        return "+2010" + String.format("%08d",
                Math.abs(UUID.randomUUID().getLeastSignificantBits() % 100_000_000L));
    }
}
