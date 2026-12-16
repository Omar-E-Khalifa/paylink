package com.uni.paylink.web;

import static org.hamcrest.Matchers.hasItems;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The HTTP edge of Sprint 1: field validation, the JWT role rules and the audited verification
 * decision. It runs against the same embedded PostgreSQL as the service tests, so the audit row
 * and the wallet row are read back from the real schema.
 */
@AutoConfigureMockMvc
class HttpApiTest extends DatabaseTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtService jwt;

    @Autowired
    private AccountService accounts;

    @Autowired
    private AuditService audit;

    @Autowired
    private WalletService wallets;

    @Test
    void registrationListsEveryRejectedField() throws Exception {
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.fields[*].field",
                        hasItems("fullName", "email", "phone", "password")));
    }

    @Test
    void theOldAuthMePathIsGoneAndTheNewOneRequiresAToken() throws Exception {
        mvc.perform(get("/api/auth/me"))
                .andExpect(status().isNotFound());

        mvc.perform(get("/api/accounts/me"))
                .andExpect(status().isUnauthorized());

        UserView customer = accounts.register(request("Me Customer"));
        String token = jwt.generateToken(customer.id(), UserRole.CUSTOMER);

        mvc.perform(get("/api/accounts/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(customer.id().toString()));
    }

    @Test
    void theWalletEndpointRejectsAMissingToken() throws Exception {
        mvc.perform(get("/api/wallets/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void onlyAnAdminCreatesIdentityAccounts() throws Exception {
        UserView admin = accounts.createAccount(request("Http Admin"), UserType.ADMIN,
                WalletService.SYSTEM_ACTOR_ID);
        String customerToken = jwt.generateToken(UUID.randomUUID(), UserRole.CUSTOMER);
        String adminToken = jwt.generateToken(admin.id(), UserRole.ADMIN);
        String body = "{\"fullName\":\"New Agent\",\"email\":\"agent-http-"
                + UUID.randomUUID() + "@example.com\",\"phone\":\"+201000000001\","
                + "\"password\":\"password123\"}";

        mvc.perform(post("/api/admin/accounts")
                        .param("userType", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/admin/accounts")
                        .param("userType", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userType").value("AGENT"));
    }

    @Test
    void supportAndAdminApproveVerificationAndTheDecisionIsAudited() throws Exception {
        UserView customer = accounts.register(request("Verify Me"));
        UserView support = accounts.createAccount(request("Http Support"), UserType.SUPPORT,
                WalletService.SYSTEM_ACTOR_ID);
        String customerToken = jwt.generateToken(customer.id(), UserRole.CUSTOMER);
        String supportToken = jwt.generateToken(support.id(), UserRole.SUPPORT);
        String path = "/api/admin/accounts/" + customer.id() + "/verify";

        mvc.perform(post(path)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        mvc.perform(post(path)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationLevel").value("VERIFIED"));

        List<AuditEntryView> trail = audit.history("USER", customer.id().toString());
        assertEquals(1, trail.size());
        assertEquals("ACCOUNT_VERIFIED", trail.get(0).action());
        assertEquals(support.id(), trail.get(0).actorId());
        assertEquals("BASIC", trail.get(0).details().get("from"));
        assertEquals("VERIFIED", trail.get(0).details().get("to"));
    }

    @Test
    void auditIsReadableByAuditorAndAdminOnly() throws Exception {
        String customerToken = jwt.generateToken(UUID.randomUUID(), UserRole.CUSTOMER);
        String auditorToken = jwt.generateToken(UUID.randomUUID(), UserRole.AUDITOR);

        mvc.perform(get("/api/audit"))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/api/audit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/audit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + auditorToken))
                .andExpect(status().isOk());
    }

    @Test
    void aTopUpNeedsAClientReferenceAndTheSameReferenceCreditsOnce() throws Exception {
        UserView customer = accounts.register(request("Top Up Customer"));
        String token = jwt.generateToken(customer.id(), UserRole.CUSTOMER);
        String reference = "topup-" + UUID.randomUUID();

        mvc.perform(post("/api/wallets/me/top-ups")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":10.00}")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields[*].field", hasItems("reference")));

        String body = "{\"reference\":\"" + reference + "\",\"amount\":10.00}";
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/api/wallets/me/top-ups")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isOk());
        }

        UUID walletId = wallets.getWalletId(customer.id());
        assertEquals(new Money(new java.math.BigDecimal("10.00")),
                wallets.getAvailableBalance(walletId));
        assertEquals(1, wallets.getTransactionHistory(walletId).size());
    }

    @Test
    void notificationsEndpointsEnforceAuthAndRoles() throws Exception {
        UserView customer = accounts.register(request("Notify Api Customer"));
        String customerToken = jwt.generateToken(customer.id(), UserRole.CUSTOMER);
        String adminToken = jwt.generateToken(UUID.randomUUID(), UserRole.ADMIN);

        mvc.perform(get("/api/notifications/me"))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/api/notifications/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk());

        mvc.perform(get("/api/admin/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/admin/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    private static RegisterRequest request(String name) {
        return new RegisterRequest(name,
                "http-" + UUID.randomUUID() + "@example.com", "+2010" + phoneSuffix(),
                "password123");
    }

    private static String phoneSuffix() {
        return String.format("%08d",
                Math.abs(UUID.randomUUID().getLeastSignificantBits() % 100_000_000L));
    }
}
