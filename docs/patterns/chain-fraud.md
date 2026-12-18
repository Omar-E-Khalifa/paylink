# Chain of Responsibility: ordered fraud checks before any money moves

**Where:** root contract `com.uni.paylink.FraudCheckService`; implementation in
`fraud/service` (`FraudRule`, `FraudChain`, `FraudServiceImpl`, `FraudConfig`,
`BlockedAccountRule`, `VelocityRule`, `DailyLimitRule`), `fraud/entity` (`AccountBlock`),
`fraud/repository` and `fraud/controller`
**Author:** Marwan Haitham El-Sayed (Member 1)
**Requirements:** brief 2.6 (daily limit, velocity rule, blocked account), US-24, US-27,
US-31, NFR-08

## 1. Problem

Before a wallet hold is placed, Payment Processing must answer a set of independent
questions about the attempt:

1. Is the customer's account blocked (by support or by a still-active velocity block)?
2. Has the account made too many attempts in the last 60 seconds, and should this attempt
   create a ten-minute block?
3. Would the payment plus today's spend exceed the configured daily limit for the
   customer's verification level (Basic 5,000 EGP, Verified 30,000 EGP)?

Each rule has its own data and can deny with a stable rule code and a customer-readable
reason. The first denial wins; no funds are held on denial. The rules must be easy to
reorder or extend without editing Payment Processing, and the caller must not import the
fraud module's entities, DTOs or repositories (`ADR-0001`, `ADR-0002`).

## 2. Code before (without the pattern)

The tempting shape is a single method in the payment service with hard-coded checks:

```java
if (accountBlockRepository.findActive(customerId, now).isPresent()) {
    throw new Rejected("ACCOUNT_BLOCKED", "Account is blocked");
}
if (recentAttempts >= 5) {
    accountBlockRepository.save(/* duplicate velocity logic here */);
    throw new Rejected("VELOCITY", "More than 5 payments in 60 seconds");
}
BigDecimal limit = customer.verified() ? new BigDecimal("30000") : new BigDecimal("5000");
if (spentToday.add(total).compareTo(limit) > 0) {
    throw new Rejected("DAILY_LIMIT_EXCEEDED", "Daily limit exceeded");
}
```

Problems:
- Payment Processing depends on fraud tables and hard-coded limit values.
- Admin edits to `limit_rules` (`US-21`) need a code change.
- Adding a rule means editing and retesting the payment transaction.
- An exception-based negative path couples the caller to exception types and prevents
  recording the attempt's rule code cleanly.

## 3. AI prompt and answer

**Tool:** DeepSeek V4.1 Flash (OpenCode), Day 1 implementation session.

> "Implement the fraud checks for PayLink as a Chain of Responsibility before the wallet
> hold: blocked account, velocity (more than 5 attempts in 60 s blocks for 10 minutes),
> daily limit for Basic 5,000 EGP and Verified 30,000 EGP. Respect the modular monolith
> boundaries in ADR-0001/ADR-0002; Payment Processing calls a shared-kernel port and must
> not import fraud DTOs or entities; limits are configured in `limit_rules` via
> `LimitService`. Add `V2_8` account blocks and tests."

**Answer (summary):** the AI created `AccountBlock` with support and velocity sources and
an expiry, `V2_8__fraud.sql`, `FraudRule` linked to a `next` rule, three concrete rules,
`FraudChain`, `FraudServiceImpl`, and the support block/unblock endpoints. It proposed a
`FraudCheckService` port with a `Command` record and a `Decision` record.

## 4. Team critique (what review changed)

1. **Rejected: putting the port inside the `fraud` package.** That would force Payment
   Processing to compile against `fraud` just to call it, and the shared-kernel rule
   (zero module imports) would be broken. `FraudCheckService` lives at
   `com.uni.paylink`, with nested `Command` and `Decision` records so no fraud DTO is
   exposed. `ModuleBoundaryTest` asserts the shared kernel imports no module classes.
2. **Rejected: hard-coded limits in the rules.** The daily rule now asks
   `AccountService.me(customerId)` for the verification level and
   `LimitService.dailyLimit(level)` for the configured value; admins can change limits
   without a release (`US-21`).
3. **Fixed: the velocity block needed its own transaction to survive a rejected
   payment.** `FraudServiceImpl.check` is `@Transactional`; when the sixth attempt is
   rejected, `VelocityRule` saves the `AccountBlock` (blocked until `requestedAt + 10m`)
   and the block row is kept. `BlockedAccountRule` is ordered first, so an expired or
   support block is evaluated before velocity; a still-active block rejects immediately.
4. **Fixed: chain order and wiring were implicit.** The order is declared in one place,
   `FraudConfig`:

   ```java
   blocked.linkWith(velocity).linkWith(daily);
   return new FraudChain(blocked);
   ```

   Each rule only knows its own test; `FraudRule.check` passes on `Optional.empty()` and
   returns the first denial otherwise. No rule imports another rule.
5. **Kept: reason and rule code in the decision.** `Decision.deny(rule, reason)` and
   `Decision.block(...)` return a non-null code plus a readable message and optional
   `blockedUntil`; Payment Processing maps a denial to `REJECTED` with no hold. The
   `AccountBlock` table also stores who blocked/lifted and why, audited by `AuditService`.

## 5. Final code

```java
public abstract class FraudRule {
    private FraudRule next;

    public final FraudRule linkWith(FraudRule nextRule) {
        this.next = Objects.requireNonNull(nextRule, "nextRule");
        return nextRule;
    }

    public final Decision check(Command command) {
        Objects.requireNonNull(command, "command");
        Optional<Decision> denial = evaluate(command);
        if (denial.isPresent()) {
            return denial.get();
        }
        return next == null ? Decision.allow() : next.check(command);
    }

    protected abstract Optional<Decision> evaluate(Command command);
}
```

The three links:

```java
final class BlockedAccountRule extends FraudRule {          // 1. support or velocity block
    protected Optional<Decision> evaluate(Command command) {
        return blocks.findActive(command.customerId(), command.requestedAt()).stream()
                .findFirst()
                .map(block -> Decision.block("ACCOUNT_BLOCKED", message(block), block.getBlockedUntil()));
    }
}

final class VelocityRule extends FraudRule {                // 2. 6th attempt in 60 s
    protected Optional<Decision> evaluate(Command command) {
        if (command.recentPaymentCount() < 5) return Optional.empty();
        Instant until = command.requestedAt().plus(Duration.ofMinutes(10));
        blocks.save(AccountBlock.velocity(command.customerId(), REASON, command.requestedAt(), until));
        return Optional.of(Decision.block("VELOCITY", REASON + "; account blocked until " + until, until));
    }
}

final class DailyLimitRule extends FraudRule {              // 3. configured limit by level
    protected Optional<Decision> evaluate(Command command) {
        String level = accounts.me(command.customerId()).verificationLevel();
        Money limit = limits.dailyLimit(level);
        Money projected = command.spentToday().add(command.amount());
        return projected.isGreaterThan(limit)
                ? Optional.of(Decision.deny("DAILY_LIMIT_EXCEEDED",
                        "Daily limit exceeded for " + level + ": ..."))
                : Optional.empty();
    }
}
```

## 6. Tests that pin it down

- `FraudServiceTest`: exact Basic and Verified daily limits, four attempts allowed,
  fifth attempt (sixth including current) blocks for ten minutes, active block rejects,
  expired block allows again.
- `FraudApiTest`: support block/unblock is role-protected, records audits and makes
  `fraud.check` deny until unblocked.
- `AccountBlocksMigrationTest`: `V2_8` constraints and indexes.
- `HardCasesTest` / `PaymentPersistenceTest`: payment API rejects before holding funds
  and never charges a blocked account.
- `ModuleBoundaryTest`: the shared-kernel contract stays free of module imports.
