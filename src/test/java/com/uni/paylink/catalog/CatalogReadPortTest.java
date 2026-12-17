package com.uni.paylink.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uni.paylink.Money;
import com.uni.paylink.UserType;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.catalog.dto.BillerServiceView;
import com.uni.paylink.catalog.dto.BillerView;
import com.uni.paylink.catalog.dto.CreateBillerRequest;
import com.uni.paylink.catalog.dto.CreateBillerServiceRequest;
import com.uni.paylink.catalog.dto.ServiceFieldRequest;
import com.uni.paylink.catalog.dto.ServiceFieldView;
import com.uni.paylink.catalog.service.BillerCatalog;
import com.uni.paylink.catalog.service.CatalogAdminService;
import com.uni.paylink.catalog.service.CatalogBrowsingService;
import com.uni.paylink.support.DatabaseTest;
import com.uni.paylink.wallet.service.WalletService;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * The read port Payment Processing uses (ADR-0003) and the customer browse agree on the same
 * V2_7 rows: seeded services publish their fields and range, and an admin addition or disable is
 * visible through both immediately while old services stay resolvable with active = false.
 */
@Transactional
class CatalogReadPortTest extends DatabaseTest {

    private static final UUID ELECTRICITY =
            UUID.fromString("11000000-0000-0000-0000-000000000001");
    private static final UUID MOBILE =
            UUID.fromString("11000000-0000-0000-0000-000000000003");

    @Autowired
    private BillerCatalog catalog;

    @Autowired
    private CatalogBrowsingService browsing;

    @Autowired
    private CatalogAdminService admin;

    @Autowired
    private AccountService accounts;

    @Test
    void seededServicesPublishTheirBillerRangeAndFieldsThroughTheReadPort() {
        BillerServiceView electro = catalog.findService(ELECTRICITY).orElseThrow();
        assertEquals("ELECTROCO", electro.billerCode());
        assertEquals("ELECTRICITY", electro.serviceCode());
        assertEquals(new Money(new BigDecimal("5.00")), electro.minAmount());
        assertEquals(new Money(new BigDecimal("10000.00")), electro.maxAmount());
        assertTrue(electro.active());
        assertEquals(List.of(new ServiceFieldView("meterNumber", "Meter number", true,
                "^[0-9]{6,20}$")), electro.fields());

        BillerServiceView mobile = catalog.findService(MOBILE).orElseThrow();
        assertEquals("TOPUPNET", mobile.billerCode());
        assertEquals("phoneNumber", mobile.fields().get(0).name());
        assertEquals(List.of("ELECTRICITY", "MOBILE", "WATER"),
                List.copyOf(browsing.browse().keySet()));
        assertTrue(catalog.findService(UUID.randomUUID()).isEmpty());
    }

    @Test
    void adminChangesAreVisibleThroughTheReadPortAndDisablingKeepsTheServiceResolvable() {
        UUID adminId = accounts.createAccount(new RegisterRequest("Catalog Read Admin",
                "catalog-read-" + UUID.randomUUID() + "@example.com",
                "+2010" + String.format("%08d",
                        Math.abs(UUID.randomUUID().getLeastSignificantBits() % 100_000_000L)),
                "password123"), UserType.ADMIN, WalletService.SYSTEM_ACTOR_ID).id();

        BillerView created = admin.createBiller(new CreateBillerRequest("netco", "NetCo",
                List.of(new CreateBillerServiceRequest("internet", "Internet bills",
                        new BigDecimal("10.00"), new BigDecimal("5000.00"),
                        List.of(new ServiceFieldRequest("accountId", "Account ID", true,
                                "^[A-Z0-9]{6}$"))))), adminId);
        UUID serviceId = created.services().get(0).id();

        BillerServiceView active = catalog.findService(serviceId).orElseThrow();
        assertEquals("NETCO", active.billerCode());
        assertEquals("INTERNET", active.serviceCode());
        assertEquals(new Money(new BigDecimal("10.00")), active.minAmount());
        assertEquals("Account ID", active.fields().get(0).label());
        assertTrue(active.active());

        admin.disableBiller(created.id(), adminId);
        BillerServiceView disabled = catalog.findService(serviceId).orElseThrow();
        assertFalse(disabled.active(), "a disabled biller makes its services unavailable");
        assertEquals("INTERNET", disabled.serviceCode(),
                "old payments still resolve the service from the read port");
        assertTrue(browsing.browse().getOrDefault("INTERNET", List.of()).isEmpty());
    }
}
