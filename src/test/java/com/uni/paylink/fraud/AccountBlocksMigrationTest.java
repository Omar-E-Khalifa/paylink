package com.uni.paylink.fraud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.uni.paylink.support.DatabaseTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/** V2_8 on a real PostgreSQL: account_blocks exists and only accepts a real customer. */
class AccountBlocksMigrationTest extends DatabaseTest {

    private static final UUID SYSTEM_ACTOR =
            UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void accountBlocksTableExists() {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM account_blocks", Integer.class);

        assertEquals(0, count);
    }

    @Test
    void aBlockMustReferenceAnExistingCustomerAndHaveAnActorOrAnExpiry() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO account_blocks (id, user_id, rule, reason, blocked_at, blocked_by)"
                        + " VALUES (?, ?, 'SUPPORT', 'unknown user', now(), ?)",
                UUID.randomUUID(), UUID.randomUUID(), SYSTEM_ACTOR));

        UUID customer = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, user_type, full_name, verification_level, password_hash)"
                + " VALUES (?, 'CUSTOMER', 'Block Test', 'BASIC', 'x')", customer);
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO account_blocks (id, user_id, rule, reason, blocked_at)"
                        + " VALUES (?, ?, 'SUPPORT', 'no actor and no expiry', now())",
                UUID.randomUUID(), customer));
    }
}
