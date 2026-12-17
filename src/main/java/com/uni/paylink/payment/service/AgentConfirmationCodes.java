package com.uni.paylink.payment.service;

import com.uni.paylink.Money;
import com.uni.paylink.payment.dto.AgentCodeView;
import com.uni.paylink.payment.exception.AgentTemporarilyLockedException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Confirmation codes for agent payments (A-08), with no table: a code is an HMAC of the customer,
 * the service, the bill identifier, the amount and a time period, cut to 6 digits. Only the
 * customer can ask for one, so a matching code proves the customer agreed to this exact payment.
 *
 * <p>A code works in the period it was made in and the next one. An agent who sends five wrong
 * codes within ten minutes is locked for the rest of those ten minutes, so the code cannot be
 * guessed. The count is kept in memory: it resets on restart, which only shortens a lock.
 */
final class AgentConfirmationCodes {

    private static final int MAX_WRONG_CODES = 5;
    private static final Duration LOCK_WINDOW = Duration.ofMinutes(10);

    private final SecretKeySpec key;
    private final Duration validity;
    private final Clock clock;
    private final Map<UUID, Deque<Instant>> wrongCodes = new ConcurrentHashMap<>();

    AgentConfirmationCodes(String secret, Duration validity, Clock clock) {
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        this.validity = validity;
        this.clock = clock;
    }

    AgentCodeView issue(UUID customerId, UUID serviceId, String account, Money amount) {
        long period = period(Instant.now(clock));
        return new AgentCodeView(code(period, customerId, serviceId, account, amount),
                Instant.ofEpochMilli((period + 2) * validity.toMillis()));
    }

    boolean confirms(String code, UUID customerId, UUID serviceId, String account, Money amount) {
        if (code == null) {
            return false;
        }
        long period = period(Instant.now(clock));
        return same(code, code(period, customerId, serviceId, account, amount))
                | same(code, code(period - 1, customerId, serviceId, account, amount));
    }

    void requireNotLocked(UUID agentId) {
        Deque<Instant> recent = recentWrongCodes(agentId);
        synchronized (recent) {
            if (recent.size() >= MAX_WRONG_CODES) {
                throw new AgentTemporarilyLockedException(recent.peekFirst().plus(LOCK_WINDOW));
            }
        }
    }

    void recordWrongCode(UUID agentId) {
        Deque<Instant> recent = recentWrongCodes(agentId);
        synchronized (recent) {
            recent.addLast(Instant.now(clock));
        }
    }

    private Deque<Instant> recentWrongCodes(UUID agentId) {
        Deque<Instant> recent = wrongCodes.computeIfAbsent(agentId, id -> new ArrayDeque<>());
        Instant cutoff = Instant.now(clock).minus(LOCK_WINDOW);
        synchronized (recent) {
            while (!recent.isEmpty() && !recent.peekFirst().isAfter(cutoff)) {
                recent.removeFirst();
            }
        }
        return recent;
    }

    private long period(Instant at) {
        return at.toEpochMilli() / validity.toMillis();
    }

    private String code(long period, UUID customerId, UUID serviceId, String account, Money amount) {
        String message = customerId + "|" + serviceId + "|" + account + "|" + amount.amount().toPlainString()
                + "|" + period;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            byte[] digest = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            int number = ByteBuffer.wrap(digest, 0, 4).getInt() & 0x7fffffff;
            return String.format("%06d", number % 1_000_000);
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("HmacSHA256 is not available", impossible);
        }
    }

    private static boolean same(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
