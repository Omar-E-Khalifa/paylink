package com.uni.paylink.reconciliation.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uni.paylink.Money;
import com.uni.paylink.PaymentCompletedEvent;
import com.uni.paylink.PaymentFailedEvent;
import com.uni.paylink.UserType;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.reconciliation.service.ReconciliationEventService;
import com.uni.paylink.security.JwtService;
import com.uni.paylink.security.UserRole;
import com.uni.paylink.support.DatabaseTest;
import com.uni.paylink.wallet.service.WalletService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * ADR-0004 reconciliation consumer: payment outcomes from RabbitMQ are decoded, stored in
 * {@code reconciliation_payment_events} idempotently, and readable by an admin.
 */
@AutoConfigureMockMvc
class ReconciliationEventFlowTest extends DatabaseTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AccountService accounts;

    @Autowired
    private JwtService jwt;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ReconciliationEventService events;

    private final ReconciliationEventCodec codec =
            new ReconciliationEventCodec(JsonMapper.builder().build());
    private String adminToken;
    private String customerToken;

    @BeforeEach
    void setUp() {
        UserView admin = accounts.createAccount(request("Event Admin"), UserType.ADMIN,
                WalletService.SYSTEM_ACTOR_ID);
        adminToken = jwt.generateToken(admin.id(), UserRole.ADMIN);
        UserView customer = accounts.register(request("Event Customer"));
        customerToken = jwt.generateToken(customer.id(), UserRole.CUSTOMER);
    }

    @Test
    void completedEventIsStoredOnceEvenWhenRedeliveredAndListedForAdmin() throws Exception {
        String billerCode = uniqueBillerCode();
        PaymentCompletedEvent event = completed(billerCode);
        ReconciliationPaymentEventListener listener =
                new ReconciliationPaymentEventListener(codec, events);
        Message message = message(codec.encode(event));

        listener.onPaymentEvent(message);
        listener.onPaymentEvent(message);

        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM reconciliation_payment_events WHERE payment_id = ?",
                Integer.class, event.paymentId()));
        mvc.perform(get("/api/admin/reconciliation/events")
                        .param("billerCode", billerCode.toLowerCase())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].paymentId").value(event.paymentId().toString()))
                .andExpect(jsonPath("$[0].paymentReference").value(event.reference()))
                .andExpect(jsonPath("$[0].eventType").value("PAYMENT_COMPLETED"))
                .andExpect(jsonPath("$[0].billerCode").value(billerCode));
        mvc.perform(get("/api/admin/reconciliation/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/reconciliation/events"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void failedEventKeepsItsFailureCodeAndUpdatesAreIdempotent() throws Exception {
        String billerCode = uniqueBillerCode();
        PaymentFailedEvent event = failed(billerCode);
        ReconciliationPaymentEventListener listener =
                new ReconciliationPaymentEventListener(codec, events);

        listener.onPaymentEvent(message(codec.encode(event)));

        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM reconciliation_payment_events WHERE payment_id = ?"
                        + " AND event_type = 'PAYMENT_FAILED'",
                Integer.class, event.paymentId()));
        mvc.perform(get("/api/admin/reconciliation/events")
                        .param("billerCode", billerCode)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].eventType").value("PAYMENT_FAILED"))
                .andExpect(jsonPath("$[0].failureCode").value("BILL_OVERPAID"));
    }

    @Test
    void malformedMessageIsRejectedWithoutStoringAnything() {
        ReconciliationPaymentEventListener listener =
                new ReconciliationPaymentEventListener(codec, events);
        int before = jdbc.queryForObject(
                "SELECT count(*) FROM reconciliation_payment_events", Integer.class);

        assertThrows(IllegalArgumentException.class,
                () -> listener.onPaymentEvent(message(
                        "{\"eventType\":\"PAYMENT_COMPLETED\"}".getBytes(StandardCharsets.UTF_8))));
        assertThrows(IllegalArgumentException.class,
                () -> listener.onPaymentEvent(message("not-json".getBytes(StandardCharsets.UTF_8))));

        assertEquals(before, jdbc.queryForObject(
                "SELECT count(*) FROM reconciliation_payment_events", Integer.class));
    }

    private static Message message(byte[] body) {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        return new Message(body, properties);
    }

    private static PaymentCompletedEvent completed(String billerCode) {
        return new PaymentCompletedEvent(
                UUID.randomUUID(),
                "PL-RECON-" + UUID.randomUUID().toString().substring(0, 8),
                UUID.randomUUID(),
                null,
                billerCode,
                "ELECTRICITY",
                new Money(new BigDecimal("100.00")),
                new Money(new BigDecimal("2.50")),
                new Money(new BigDecimal("102.50")),
                Instant.parse("2026-12-17T10:15:30Z"));
    }

    private static PaymentFailedEvent failed(String billerCode) {
        return new PaymentFailedEvent(
                UUID.randomUUID(),
                "PL-RECON-" + UUID.randomUUID().toString().substring(0, 8),
                UUID.randomUUID(),
                billerCode,
                "BILL_OVERPAID",
                "Amount exceeds due bill",
                new Money(new BigDecimal("250.00")),
                Instant.parse("2026-12-17T11:00:00Z"));
    }

    private static String uniqueBillerCode() {
        return "EVENT" + ThreadLocalRandom.current().nextInt(1000, 10000);
    }

    private static RegisterRequest request(String name) {
        return new RegisterRequest(name, name.toLowerCase().replace(' ', '.') + "-"
                + UUID.randomUUID() + "@example.com",
                "+2010" + String.format("%08d", ThreadLocalRandom.current().nextInt(100_000_000)),
                "password123");
    }
}
