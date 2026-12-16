package com.uni.paylink;

import java.time.Instant;
import java.util.UUID;

/**
 * Shared-kernel port for FR-18/FR-19 fraud checks.
 *
 * <p>Payment Processing calls this synchronously before any money moves (ADR-0002):
 * a denied decision rejects the payment while the hold has not been placed yet. The
 * interface lives at the module root so neither {@code payment} nor {@code fraud} has to
 * import the other's entity or DTO package, and it only uses JDK types plus the
 * shared-kernel {@link Money} value.
 *
 * <p>The implementation is owned by the {@code fraud} module. It reads its own
 * {@code account_blocks} row and the configured daily limits; the caller supplies the
 * per-request context it can compute from its own data (today's spend and the velocity
 * count) so {@code fraud} never has to depend back on {@code payment}.
 */
public interface FraudCheckService {

    /**
     * Evaluates all fraud rules for one payment attempt.
     *
     * @param command the payment context; never {@code null}
     * @return an allowed or denied decision; never {@code null}
     */
    Decision check(Command command);

    /**
     * Input to a fraud check. Only primitives, ids, {@link Money} and {@link Instant} are
     * used so the contract stays free of module-owned types.
     *
     * @param customerId         the paying customer
     * @param walletId           the wallet that would be held
     * @param billerId           the target biller
     * @param serviceId          the target biller service
     * @param accountIdentifier  the bill/account identifier being paid
     * @param amount             the total that would leave the wallet (bill + fee)
     * @param spentToday         amount already spent by this customer today
     * @param recentPaymentCount payments started by this customer in the last 60 seconds
     * @param requestedAt        the instant used for the velocity window
     */
    record Command(
            UUID customerId,
            UUID walletId,
            UUID billerId,
            UUID serviceId,
            String accountIdentifier,
            Money amount,
            Money spentToday,
            int recentPaymentCount,
            Instant requestedAt) {
    }

    /**
     * Result of a fraud check.
     *
     * @param allowed      true only when every rule passed
     * @param rule         the violated rule code when denied, otherwise {@code null}
     * @param reason       a human-readable explanation when denied, otherwise {@code null}
     * @param blockedUntil when the account was blocked, the end of the block; otherwise
     *                     {@code null}
     */
    record Decision(boolean allowed, String rule, String reason, Instant blockedUntil) {

        public static Decision allow() {
            return new Decision(true, null, null, null);
        }

        public static Decision deny(String rule, String reason) {
            return new Decision(false, rule, reason, null);
        }

        public static Decision block(String rule, String reason, Instant blockedUntil) {
            return new Decision(false, rule, reason, blockedUntil);
        }
    }
}
