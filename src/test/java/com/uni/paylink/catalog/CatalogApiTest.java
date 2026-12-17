package com.uni.paylink.catalog;

import static org.hamcrest.Matchers.hasItems;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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
import org.springframework.transaction.annotation.Transactional;

/**
 * US-06, US-07 and US-08: customers browse active billers grouped by service type with each
 * service's required fields, and an administrator adds, edits, disables and re-enables billers
 * and services with every change audited.
 */
@AutoConfigureMockMvc
@Transactional
class CatalogApiTest extends DatabaseTest {

    private static final String ELECTROCO_BILLER = "10000000-0000-0000-0000-000000000001";
    private static final String ELECTRICITY = "11000000-0000-0000-0000-000000000001";
    private static final String WATER = "11000000-0000-0000-0000-000000000002";
    private static final String MOBILE = "11000000-0000-0000-0000-000000000003";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtService jwt;

    @Autowired
    private AccountService accounts;

    @Autowired
    private AuditService audit;

    @Test
    void customersSeeActiveBillersGroupedByServiceTypeWithRequiredFields() throws Exception {
        String customer = customerToken();

        mvc.perform(get("/api/catalog/services"))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/api/catalog/services")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$['ELECTRICITY'][0].billerId").value(ELECTROCO_BILLER))
                .andExpect(jsonPath("$['ELECTRICITY'][0].billerCode").value("ELECTROCO"))
                .andExpect(jsonPath("$['ELECTRICITY'][0].serviceCode").value("ELECTRICITY"))
                .andExpect(jsonPath("$['ELECTRICITY'][0].active").value(true))
                .andExpect(jsonPath("$['ELECTRICITY'][0].fields[0].name").value("meterNumber"))
                .andExpect(jsonPath("$['ELECTRICITY'][0].fields[0].label").value("Meter number"))
                .andExpect(jsonPath("$['ELECTRICITY'][0].fields[0].required").value(true))
                .andExpect(jsonPath("$['WATER'][0].billerCode").value("AQUACO"))
                .andExpect(jsonPath("$['WATER'][0].fields[0].name").value("accountNumber"))
                .andExpect(jsonPath("$['MOBILE'][0].billerCode").value("TOPUPNET"))
                .andExpect(jsonPath("$['MOBILE'][0].fields[0].name").value("phoneNumber"))
                .andExpect(jsonPath("$['MOBILE'][0].fields[0].label").value("Phone number"))
                .andExpect(jsonPath("$['INTERNET']").doesNotExist());

        mvc.perform(get("/api/catalog/services/" + ELECTRICITY)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.billerName").value("ElectroCo"))
                .andExpect(jsonPath("$.serviceName").value("Electricity bill"))
                .andExpect(jsonPath("$.minAmount.amount").exists())
                .andExpect(jsonPath("$.maxAmount.amount").exists())
                .andExpect(jsonPath("$.fields[0].name").value("meterNumber"))
                .andExpect(jsonPath("$.fields[0].pattern").value("^[0-9]{6,20}$"));

        mvc.perform(get("/api/catalog/services/" + MOBILE + "/fields")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("phoneNumber"))
                .andExpect(jsonPath("$[0].required").value(true));

        mvc.perform(get("/api/catalog/services/" + UUID.randomUUID() + "/fields")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customer))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("catalog_service_not_found"));
    }

    @Test
    void adminAddsEditsAndDisablesBillersAndServicesWithAnAuditTrail() throws Exception {
        UserView admin = adminAccount();
        String token = jwt.generateToken(admin.id(), UserRole.ADMIN);

        String created = mvc.perform(post("/api/admin/billers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"netco","name":"NetCo","services":[{
                                  "code":"internet","name":"Internet bills",
                                  "minAmount":10.00,"maxAmount":5000.00,
                                  "fields":[{"name":"accountId","label":"Account ID",
                                             "required":true,"pattern":"^[A-Z0-9]{6}$"}]}]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("NETCO"))
                .andExpect(jsonPath("$.name").value("NetCo"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.services[0].code").value("INTERNET"))
                .andExpect(jsonPath("$.services[0].active").value(true))
                .andExpect(jsonPath("$.services[0].fields[0].name").value("accountId"))
                .andReturn().getResponse().getContentAsString();
        String billerId = JsonPath.read(created, "$.id");
        String serviceId = JsonPath.read(created, "$.services[0].id");

        String customer = customerToken();
        mvc.perform(get("/api/catalog/services")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$['INTERNET'][0].billerCode").value("NETCO"))
                .andExpect(jsonPath("$['INTERNET'][0].fields[0].label").value("Account ID"));

        mvc.perform(put("/api/admin/billers/" + billerId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"NetCo Egypt\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("NetCo Egypt"));

        mvc.perform(put("/api/admin/billers/" + billerId + "/services/" + serviceId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Internet Home","minAmount":15.00,"maxAmount":4000.00,
                                 "fields":[{"name":"accountId","label":"Account ID",
                                            "required":true,"pattern":"^[A-Z0-9]{6}$"},
                                           {"name":"phoneNumber","label":"Phone number",
                                            "required":false}]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Internet Home"))
                .andExpect(jsonPath("$.fields.length()").value(2))
                .andExpect(jsonPath("$.fields[1].name").value("phoneNumber"));

        mvc.perform(get("/api/catalog/services/" + serviceId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceName").value("Internet Home"))
                .andExpect(jsonPath("$.billerName").value("NetCo Egypt"))
                .andExpect(jsonPath("$.fields.length()").value(2));

        mvc.perform(post("/api/admin/billers/" + billerId + "/services/" + serviceId + "/disable")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mvc.perform(get("/api/catalog/services/" + serviceId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customer))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/catalog/services")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$['INTERNET']").doesNotExist());
        mvc.perform(get("/api/admin/billers/" + billerId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.services[0].active").value(false));

        mvc.perform(post("/api/admin/billers/" + billerId + "/services/" + serviceId + "/enable")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
        mvc.perform(get("/api/catalog/services/" + serviceId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customer))
                .andExpect(status().isOk());

        mvc.perform(post("/api/admin/billers/" + billerId + "/disable")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        mvc.perform(get("/api/catalog/services/" + serviceId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customer))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/catalog/services")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$['INTERNET']").doesNotExist());
        mvc.perform(get("/api/admin/billers/" + billerId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.services[0].active").value(true));

        List<AuditEntryView> billerTrail = audit.history("BILLER", billerId);
        assertTrue(billerTrail.stream().anyMatch(entry -> "BILLER_CREATED".equals(entry.action())
                && admin.id().equals(entry.actorId())));
        assertTrue(billerTrail.stream().anyMatch(entry -> "BILLER_UPDATED".equals(entry.action())
                && admin.id().equals(entry.actorId())));
        assertTrue(billerTrail.stream().anyMatch(entry -> "BILLER_DISABLED".equals(entry.action())
                && admin.id().equals(entry.actorId())));
        List<AuditEntryView> serviceTrail = audit.history("BILLER_SERVICE", serviceId);
        assertTrue(serviceTrail.stream().anyMatch(entry -> "SERVICE_CREATED".equals(entry.action())
                && admin.id().equals(entry.actorId())));
        assertTrue(serviceTrail.stream().anyMatch(entry -> "SERVICE_UPDATED".equals(entry.action())
                && admin.id().equals(entry.actorId())));
        assertTrue(serviceTrail.stream().anyMatch(entry -> "SERVICE_DISABLED".equals(entry.action())
                && admin.id().equals(entry.actorId())));
        assertTrue(serviceTrail.stream().anyMatch(entry -> "SERVICE_ENABLED".equals(entry.action())
                && admin.id().equals(entry.actorId())));
    }

    @Test
    void adminCanAddAnEmptyBillerThenAddAServiceAndFieldsSeparately() throws Exception {
        String token = jwt.generateToken(adminAccount().id(), UserRole.ADMIN);
        String created = mvc.perform(post("/api/admin/billers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"cableco\",\"name\":\"CableCo\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.services.length()").value(0))
                .andReturn().getResponse().getContentAsString();
        String billerId = JsonPath.read(created, "$.id");

        String service = mvc.perform(post("/api/admin/billers/" + billerId + "/services")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"internet","name":"Cable internet",
                                 "minAmount":10.00,"maxAmount":5000.00,
                                 "fields":[{"name":"customerCode","label":"Customer code",
                                            "required":true}]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.billerCode").value("CABLECO"))
                .andExpect(jsonPath("$.code").value("INTERNET"))
                .andExpect(jsonPath("$.active").value(true))
                .andReturn().getResponse().getContentAsString();
        String serviceId = JsonPath.read(service, "$.id");

        mvc.perform(get("/api/catalog/services/" + serviceId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fields[0].name").value("customerCode"));
    }

    @Test
    void catalogAdminEndpointsRejectNonAdminsAndInvalidInput() throws Exception {
        String customer = customerToken();
        String support = jwt.generateToken(UUID.randomUUID(), UserRole.SUPPORT);
        String admin = jwt.generateToken(adminAccount().id(), UserRole.ADMIN);
        String validBiller = "{\"code\":\"newco\",\"name\":\"NewCo\"}";

        for (String token : List.of(customer, support)) {
            mvc.perform(post("/api/admin/billers")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON).content(validBiller))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/admin/billers")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isForbidden());
            mvc.perform(post("/api/admin/billers/" + ELECTROCO_BILLER + "/disable")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isForbidden());
        }

        mvc.perform(post("/api/admin/billers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.fields[*].field", hasItems("code", "name")));

        mvc.perform(post("/api/admin/billers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"bad code!\",\"name\":\"Bad Code\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_catalog_entry"));

        mvc.perform(post("/api/admin/billers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"electroco\",\"name\":\"Another Electro\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("duplicate_catalog_entry"));

        mvc.perform(post("/api/admin/billers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"otherco\",\"name\":\"electroco\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("duplicate_catalog_entry"));

        mvc.perform(post("/api/admin/billers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"rangeco","name":"RangeCo","services":[{
                                  "code":"internet","name":"Internet",
                                  "minAmount":100.00,"maxAmount":50.00,
                                  "fields":[{"name":"accountId","label":"Account ID","required":true}]}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_catalog_entry"));

        mvc.perform(post("/api/admin/billers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"nofieldsco","name":"No Fields Co","services":[{
                                  "code":"internet","name":"Internet",
                                  "minAmount":10.00,"maxAmount":50.00,"fields":[]}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"));

        mvc.perform(post("/api/admin/billers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"badfieldsco","name":"Bad Fields Co","services":[{
                                  "code":"internet","name":"Internet",
                                  "minAmount":10.00,"maxAmount":50.00,
                                  "fields":[{"name":"Account Id","label":"Account ID","required":true}]}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_catalog_entry"));

        mvc.perform(post("/api/admin/billers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"badregexco","name":"Bad Regex Co","services":[{
                                  "code":"internet","name":"Internet",
                                  "minAmount":10.00,"maxAmount":50.00,
                                  "fields":[{"name":"accountId","label":"Account ID",
                                             "required":true,"pattern":"["}]}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_catalog_entry"));

        mvc.perform(post("/api/admin/billers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"dupfieldsco","name":"Dup Fields Co","services":[{
                                  "code":"internet","name":"Internet",
                                  "minAmount":10.00,"maxAmount":50.00,
                                  "fields":[{"name":"accountId","label":"One","required":true},
                                            {"name":"accountId","label":"Two","required":true}]}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_catalog_entry"));

        mvc.perform(post("/api/admin/billers/" + UUID.randomUUID() + "/services")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"internet","name":"Internet",
                                 "minAmount":10.00,"maxAmount":50.00,
                                 "fields":[{"name":"accountId","label":"Account ID","required":true}]}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("catalog_biller_not_found"));

        mvc.perform(put("/api/admin/billers/" + ELECTROCO_BILLER + "/services/" + UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Internet","minAmount":10.00,"maxAmount":50.00,
                                 "fields":[{"name":"accountId","label":"Account ID","required":true}]}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("catalog_service_not_found"));

        mvc.perform(put("/api/admin/billers/" + UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Missing Biller\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("catalog_biller_not_found"));

        mvc.perform(post("/api/admin/billers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"dupserviceco","name":"Dup Service Co","services":[
                                  {"code":"internet","name":"One","minAmount":10.00,"maxAmount":50.00,
                                   "fields":[{"name":"accountId","label":"Account ID","required":true}]},
                                  {"code":"INTERNET","name":"Two","minAmount":10.00,"maxAmount":50.00,
                                   "fields":[{"name":"accountId","label":"Account ID","required":true}]}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_catalog_entry"));
    }

    private UserView adminAccount() {
        return accounts.createAccount(request("Catalog Admin"), UserType.ADMIN,
                WalletService.SYSTEM_ACTOR_ID);
    }

    private String customerToken() {
        return jwt.generateToken(UUID.randomUUID(), UserRole.CUSTOMER);
    }

    private static RegisterRequest request(String name) {
        return new RegisterRequest(name, name.toLowerCase().replace(' ', '.') + "-"
                + UUID.randomUUID() + "@example.com",
                "+2010" + String.format("%08d",
                        Math.abs(UUID.randomUUID().getLeastSignificantBits() % 100_000_000L)),
                "password123");
    }
}
