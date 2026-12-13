package com.uni.paylink.platform.audit;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uni.paylink.platform.audit.service.AuditService;
import com.uni.paylink.support.DatabaseTest;
import com.uni.paylink.wallet.service.WalletService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * US-26 says an audit record cannot be edited or deleted. That is a database rule here, not a
 * convention: the trigger from {@code V2_6} rejects both statements.
 *
 * <p>Deliberately not transactional: the point is what happens to committed rows, not to a
 * rollback that the test would hide.
 */
class AuditLogAppendOnlyTest extends DatabaseTest {

    @Autowired
    private AuditService audit;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void aCommittedRowCannotBeUpdatedOrDeleted() {
        UUID id = audit.record(WalletService.SYSTEM_ACTOR_ID, "APPEND_ONLY_PROBE", "AUDIT",
                "probe", "Prove that the audit log cannot be rewritten", null);

        assertThrows(DataAccessException.class,
                () -> jdbc.update("UPDATE audit_log SET reason = 'rewritten' WHERE id = ?", id));
        assertThrows(DataAccessException.class,
                () -> jdbc.update("DELETE FROM audit_log WHERE id = ?", id));

        assertTrue(audit.history("AUDIT", "probe").stream()
                        .anyMatch(entry -> entry.id().equals(id)),
                "the row is still there, with its original reason");
    }
}
