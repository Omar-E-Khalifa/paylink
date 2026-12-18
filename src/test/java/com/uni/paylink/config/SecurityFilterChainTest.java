package com.uni.paylink.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.catalog.service.CatalogAdminService;
import com.uni.paylink.catalog.service.CatalogBrowsingService;
import com.uni.paylink.fees.service.FeeAdminService;
import com.uni.paylink.fees.service.FeeService;
import com.uni.paylink.fees.service.LimitService;
import com.uni.paylink.fraud.repository.AccountBlockRepository;
import com.uni.paylink.notification.service.NotificationService;
import com.uni.paylink.payment.repository.PaymentRepository;
import com.uni.paylink.payment.service.PaymentService;
import com.uni.paylink.platform.service.AuditService;
import com.uni.paylink.reconciliation.service.ReconciliationEventService;
import com.uni.paylink.reconciliation.service.ReconciliationService;
import com.uni.paylink.security.AuthenticatedUser;
import com.uni.paylink.security.JwtService;
import com.uni.paylink.security.UserRole;
import com.uni.paylink.wallet.service.WalletService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Integration tests for the stateless JWT filter chain, role-based access rules, Actuator health,
 * and OpenAPI Bearer security metadata [M3-TST-01][M3-TST-06][M3-TST-07][TECH-03].
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude="
                + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
                + "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
                + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration",
        "management.health.rabbit.enabled=false"
})
@AutoConfigureMockMvc
@Import(SecurityFilterChainTest.ProbeEndpointsConfig.class)
class SecurityFilterChainTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private AccountService accountService;

    @MockitoBean
    private WalletService walletService;

    @MockitoBean
    private FeeService feeService;

    @MockitoBean
    private FeeAdminService feeAdminService;

    @MockitoBean
    private LimitService limitService;

    @MockitoBean
    private AuditService auditService;

    @MockitoBean
    private PaymentService paymentService;

    @MockitoBean
    private PaymentRepository paymentRepository;

    @MockitoBean
    private AccountBlockRepository accountBlockRepository;

    @MockitoBean
    private CatalogAdminService catalogAdminService;

    @MockitoBean
    private CatalogBrowsingService catalogBrowsingService;

    @MockitoBean
    private NotificationService notificationService;

    @MockitoBean
    private ReconciliationService reconciliationService;

    @MockitoBean
    private ReconciliationEventService reconciliationEventService;

    @Test
    void actuatorHealthIsPublicAndReportsUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void staticUiIndexHtmlIsPublic() throws Exception {
        mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk());
    }

    @Test
    void openApiSpecDeclaresGlobalBearerSchemeAndAllowsPublicOperationOverride() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("PayLink API"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.type").value("http"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme")
                        .value("bearer"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.bearerFormat")
                        .value("JWT"))
                .andExpect(jsonPath("$.paths['/api/auth/probe'].post.security").isEmpty());
    }

    @Test
    void authEndpointsRemainPublicBeforeTokenIssuance() throws Exception {
        mockMvc.perform(post("/api/auth/probe"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicAuth").value(true));
    }

    @Test
    void staleOrInvalidBearerTokenDoesNotBreakPublicEndpoints() throws Exception {
        mockMvc.perform(get("/actuator/health")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer stale.or.expired.token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(post("/api/auth/probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer stale.or.expired.token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicAuth").value(true));
    }

    @Test
    void errorEndpointIsPermittedWithoutTurningErrorsInto401() throws Exception {
        int responseStatus = mockMvc.perform(get("/error"))
                .andReturn()
                .getResponse()
                .getStatus();

        assertThat(responseStatus).isNotIn(401, 403);
    }

    @Test
    void protectedEndpointRejectsMissingOrInvalidBearerTokenWith401() throws Exception {
        mockMvc.perform(get("/api/probe/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(get("/api/probe/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tampered.or.invalid"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void validJwtPopulatesAuthenticatedUserPrincipal() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = jwtService.generateToken(userId, UserRole.CUSTOMER);

        mockMvc.perform(get("/api/probe/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(userId.toString()))
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
    }

    @Test
    void customerAndAgentCannotCallAdminRoutesWhileAdminSucceeds() throws Exception {
        String customerToken = jwtService.generateToken(UUID.randomUUID(), UserRole.CUSTOMER);
        String agentToken = jwtService.generateToken(UUID.randomUUID(), UserRole.AGENT);
        String adminToken = jwtService.generateToken(UUID.randomUUID(), UserRole.ADMIN);

        mockMvc.perform(get("/api/admin/probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(get("/api/admin/probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(get("/api/admin/probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.adminOnly").value(true));
    }

    @Test
    void methodLevelPreAuthorizeEnforcesSupportAndAdminRoles() throws Exception {
        String customerToken = jwtService.generateToken(UUID.randomUUID(), UserRole.CUSTOMER);
        String supportToken = jwtService.generateToken(UUID.randomUUID(), UserRole.SUPPORT);

        mockMvc.perform(get("/api/probe/support-only")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/probe/support-only")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.supportAccess").value(true));
    }

    @Test
    void passwordEncoderUsesBcryptHashing() {
        String encoded = passwordEncoder.encode("S3cretPass!");
        assertThat(encoded).startsWith("$2");
        assertThat(passwordEncoder.matches("S3cretPass!", encoded)).isTrue();
        assertThat(passwordEncoder.matches("WrongPass", encoded)).isFalse();
    }

    @TestConfiguration
    static class ProbeEndpointsConfig {

        @RestController
        static class ProbeController {

            @SecurityRequirements
            @PostMapping("/api/auth/probe")
            Map<String, Object> publicAuthProbe() {
                return Map.of("publicAuth", true);
            }

            @GetMapping("/api/probe/me")
            Map<String, Object> currentPrincipal(
                    @AuthenticationPrincipal AuthenticatedUser user) {
                return Map.of(
                        "userId", user.userId().toString(),
                        "role", user.role().name());
            }

            @GetMapping("/api/admin/probe")
            Map<String, Object> adminRouteProbe() {
                return Map.of("adminOnly", true);
            }

            @PreAuthorize("hasAnyRole('SUPPORT','ADMIN')")
            @GetMapping("/api/probe/support-only")
            Map<String, Object> supportMethodProbe() {
                return Map.of("supportAccess", true);
            }
        }
    }
}
