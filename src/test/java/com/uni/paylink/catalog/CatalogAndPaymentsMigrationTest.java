package com.uni.paylink.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.uni.paylink.support.DatabaseTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** V2_7 on a real PostgreSQL: the seed is there and the payment rules are enforced by the database. */
@Transactional
class CatalogAndPaymentsMigrationTest extends DatabaseTest {

    private static final String ELECTROCO = "10000000-0000-0000-0000-000000000001";
    private static final String ELECTRICITY = "11000000-0000-0000-0000-000000000001";
    private static final String WATER = "11000000-0000-0000-0000-000000000002";

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void theThreeLiveBillersAreSeededWithTheFieldTheyNeed() {
        List<String> rows = jdbc.queryForList(
                "SELECT b.code || ':' || s.code || ':' || f.name FROM billers b"
                        + " JOIN biller_services s ON s.biller_id = b.id"
                        + " JOIN biller_fields f ON f.service_id = s.id ORDER BY b.code", String.class);

        assertEquals(List.of("AQUACO:WATER:accountNumber", "ELECTROCO:ELECTRICITY:meterNumber",
                "TOPUPNET:MOBILE:phoneNumber"), rows);
    }

    @Test
    void everySeededServiceHasAFeeRule() {
        Integer withoutFee = jdbc.queryForObject("SELECT count(*) FROM biller_services s"
                + " WHERE NOT EXISTS (SELECT 1 FROM fee_rules r WHERE r.service_code = s.code)", Integer.class);

        assertEquals(0, withoutFee);
    }

    @Test
    void onlyOnePaymentPerBillCanBeInFlight() {
        Ids ids = customerWithWallet();
        insertPayment(ids, "PL-T1", "key-1", ELECTRICITY, "123456", "SENT_TO_BILLER");

        assertThrows(DataIntegrityViolationException.class,
                () -> insertPayment(ids, "PL-T2", "key-2", ELECTRICITY, "123456", "INITIATED"));
    }

    @Test
    void aServiceCanOnlyBePaidWithItsOwnBiller() {
        Ids ids = customerWithWallet();

        assertThrows(DataIntegrityViolationException.class,
                () -> insertPayment(ids, "PL-T3", "key-3", WATER, "5001", "INITIATED"));
    }

    @Test
    void statusHistoryIsAppendOnly() {
        Ids ids = customerWithWallet();
        UUID payment = insertPayment(ids, "PL-T4", "key-4", ELECTRICITY, "654321", "INITIATED");
        jdbc.update("INSERT INTO payment_status_history (id, payment_id, from_status, to_status, source, reason,"
                + " created_at) VALUES (?, ?, NULL, 'INITIATED', 'USER', 'created', now())", UUID.randomUUID(), payment);

        assertThrows(RuntimeException.class,
                () -> jdbc.update("UPDATE payment_status_history SET reason = 'edited' WHERE payment_id = ?", payment));
    }

    private record Ids(UUID customer, UUID wallet) {
    }

    private Ids customerWithWallet() {
        UUID customer = UUID.randomUUID();
        UUID wallet = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, user_type, full_name, phone, verification_level, password_hash)"
                + " VALUES (?, 'CUSTOMER', 'Migration Test', ?, 'BASIC', 'x')", customer, "0109" + customer.toString().substring(0, 7));
        jdbc.update("INSERT INTO wallets (id, user_id, user_type) VALUES (?, ?, 'CUSTOMER')", wallet, customer);
        return new Ids(customer, wallet);
    }

    private UUID insertPayment(Ids ids, String reference, String key, String service, String account, String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO payments (id, reference, idempotency_key, customer_id, wallet_id, biller_id, service_id,"
                + " account_identifier, bill_amount, fee, total_amount, status, created_at, updated_at)"
                + " VALUES (?, ?, ?, ?, ?, ?::uuid, ?::uuid, ?, 350.00, 2.50, 352.50, ?, now(), now())",
                id, reference, key, ids.customer(), ids.wallet(), ELECTROCO, service, account, status);
        return id;
    }
}
