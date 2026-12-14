package com.uni.paylink.accounts.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uni.paylink.Money;
import com.uni.paylink.UserType;
import com.uni.paylink.accounts.dto.LoginRequest;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.support.DatabaseTest;
import com.uni.paylink.wallet.service.WalletService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** US-01 registration, login and verification against the real schema. */
class AccountServiceTest extends DatabaseTest {

    @Autowired
    private AccountService accounts;

    @Autowired
    private WalletService wallets;

    @Test
    void registrationCreatesTheWalletInTheSameTransaction() {
        UserView user = accounts.register(request("Nour"));

        UUID walletId = wallets.getWalletId(user.id());
        assertEquals(Money.ZERO, wallets.getAvailableBalance(walletId));
        assertEquals("BASIC", user.verificationLevel());
        assertEquals("CUSTOMER", user.userType());
    }

    @Test
    void duplicateEmailIsRejected() {
        RegisterRequest request = request("Sara");
        accounts.register(request);

        assertThrows(EmailAlreadyUsedException.class, () -> accounts.register(request));
    }

    @Test
    void loginSucceedsWithTheRightPassword() {
        RegisterRequest request = request("Omar");
        UserView registered = accounts.register(request);

        UserView loggedIn = accounts.login(new LoginRequest(request.email(), request.password()));
        assertEquals(registered.id(), loggedIn.id());
    }

    @Test
    void loginFailsWithAWrongPassword() {
        RegisterRequest request = request("Youssef");
        accounts.register(request);

        assertThrows(InvalidCredentialsException.class,
                () -> accounts.login(new LoginRequest(request.email(), "not-the-password")));
    }

    @Test
    void upgradeTurnsBasicIntoVerified() {
        UserView user = accounts.register(request("Mariam"));

        UserView upgraded = accounts.approveVerification(user.id(),
                WalletService.SYSTEM_ACTOR_ID);

        assertEquals("VERIFIED", upgraded.verificationLevel());
        assertTrue(accounts.accounts(UserType.CUSTOMER).stream()
                .anyMatch(found -> found.id().equals(user.id())));
        assertFalse(accounts.accounts(UserType.AGENT).stream()
                .anyMatch(found -> found.id().equals(user.id())));
    }

    @Test
    void anAgentIsCreatedWithItsOwnWalletAndNoVerificationLevel() {
        UserView agent = accounts.createAccount(request("Agent One"), UserType.AGENT,
                WalletService.SYSTEM_ACTOR_ID);

        assertEquals(Money.ZERO, wallets.getAvailableBalance(wallets.getWalletId(agent.id())));
        assertNull(agent.verificationLevel());
    }

    private static RegisterRequest request(String name) {
        String email = name.toLowerCase().replace(" ", ".") + "-"
                + UUID.randomUUID() + "@example.com";
        return new RegisterRequest(name, email, phone(), "password123");
    }

    private static String phone() {
        return "+2010" + String.format("%08d",
                Math.abs(UUID.randomUUID().getLeastSignificantBits() % 100_000_000L));
    }
}
