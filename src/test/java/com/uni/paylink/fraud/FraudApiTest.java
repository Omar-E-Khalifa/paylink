package com.uni.paylink.fraud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uni.paylink.FraudCheckService;
import com.uni.paylink.FraudCheckService.Command;
import com.uni.paylink.FraudCheckService.Decision;
import com.uni.paylink.Money;
import com.uni.paylink.UserType;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.platform.dto.AuditEntryView;
import com.uni.paylink.platform.service.AuditService;
import com.uni.paylink.security.JwtService;
import com.uni.paylink.security.UserRole;
import com.uni.paylink.support.DatabaseTest;
import com.uni.paylink.wallet.service.WalletService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * US-27: support blocks and unblocks a customer account, the decision is audited, and a blocked
 * account is rejected by the fraud chain until it is unblocked.
 */
@AutoConfigureMockMvc
class FraudApiTest extends DatabaseTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AccountService accounts;

    @Autowired
    private JwtService jwt;

    @Autowired
    private AuditService audit;

    @Autowired
    private FraudCheckService fraud;

    @Test
    void supportBlocksAndUnblocksACustomerWithAnAuditTrail() throws Exception {
        UserView customer = accounts.register(request("Blocked Customer"));
        UserView support = accounts.createAccount(request("Support Agent"), UserType.SUPPORT,
                WalletService.SYSTEM_ACTOR_ID);
        String customerToken = jwt.generateToken(customer.id(), UserRole.CUSTOMER);
        String supportToken = jwt.generateToken(support.id(), UserRole.SUPPORT);
        String path = "/api/support/accounts/" + customer.id();

        mvc.perform(post(path + "/block")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Suspicious activity\"}")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        mvc.perform(post(path + "/block")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Suspicious activity\"}")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(customer.id().toString()))
                .andExpect(jsonPath("$.rule").value("SUPPORT"))
                .andExpect(jsonPath("$.reason").value("Suspicious activity"));

        Decision denied = fraud.check(command(customer));
        assertFalse(denied.allowed());
        assertEquals("ACCOUNT_BLOCKED", denied.rule());

        mvc.perform(get(path + "/blocks")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reason").value("Suspicious activity"));

        mvc.perform(post(path + "/unblock")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reason").value("Suspicious activity"))
                .andExpect(jsonPath("$[0].liftedBy").value(support.id().toString()));

        assertTrue(fraud.check(command(customer)).allowed());

        List<AuditEntryView> trail = audit.history("USER", customer.id().toString());
        assertTrue(trail.stream().anyMatch(entry -> "ACCOUNT_BLOCKED".equals(entry.action())
                && entry.actorId().equals(support.id())));
        assertTrue(trail.stream().anyMatch(entry -> "ACCOUNT_UNBLOCKED".equals(entry.action())
                && entry.actorId().equals(support.id())));
    }

    @Test
    void blockingTheSameActiveAccountAgainIsAConflict() throws Exception {
        UserView customer = accounts.register(request("Twice Blocked"));
        UserView support = accounts.createAccount(request("Support Two"), UserType.SUPPORT,
                WalletService.SYSTEM_ACTOR_ID);
        String supportToken = jwt.generateToken(support.id(), UserRole.SUPPORT);
        String path = "/api/support/accounts/" + customer.id() + "/block";

        for (int attempt = 0; attempt < 2; attempt++) {
            var request = post(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reason\":\"Fraud review\"}")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken);
            if (attempt == 0) {
                mvc.perform(request).andExpect(status().isCreated());
            } else {
                mvc.perform(request).andExpect(status().isConflict());
            }
        }
    }

    @Test
    void unblockingAnAccountThatIsNotBlockedIsAConflict() throws Exception {
        UserView customer = accounts.register(request("Not Blocked"));
        UserView support = accounts.createAccount(request("Support Three"), UserType.SUPPORT,
                WalletService.SYSTEM_ACTOR_ID);
        String supportToken = jwt.generateToken(support.id(), UserRole.SUPPORT);

        mvc.perform(post("/api/support/accounts/"
                        + customer.id() + "/unblock")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken))
                .andExpect(status().isConflict());
    }

    private static RegisterRequest request(String name) {
        return new RegisterRequest(name, name.toLowerCase().replace(' ', '.') + "-"
                + UUID.randomUUID() + "@example.com",
                "+2010" + String.format("%08d",
                        Math.abs(UUID.randomUUID().getLeastSignificantBits() % 100_000_000L)),
                "password123");
    }

    private static Command command(UserView customer) {
        return new Command(customer.id(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "123456", new Money(new BigDecimal("50.00")), Money.ZERO, 0, Instant.now());
    }
}
