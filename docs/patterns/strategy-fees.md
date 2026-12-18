# Strategy: one pricing interface, four fee models

**Where:** `fees/strategy` (`FeeStrategy`, `FixedFeeStrategy`, `PercentageFeeStrategy`, `TieredFeeStrategy`, `PromotionFeeStrategy`) and `fees/service` (`FeeStrategyRegistry`, `FeeService`, `FeeAdminService`, `CommissionService`)
**Author:** Marwan Haitham El-Sayed (Member 1)
**Requirements:** brief 2.6 (fee table and promotion), US-19, US-20, US-21, NFR-02, NFR-05

## 1. Problem

PayLink prices four services in four different ways:

| Service | Rule | Result on 350.00 EGP |
|---|---|---|
| Electricity / Water | Fixed | 2.50 EGP |
| Mobile top-up | 1.5% with a 1.00 EGP minimum | 5.25 EGP (1.00 on a 40.00 bill) |
| Internet | Tiered at 200.00 | 4.00 EGP above 200.00; 2.00 at or below |
| Any promoted service | Temporary override during a configured window | 0.00 EGP in the campaign |

The rules must live in configuration and be editable by an admin without redeploying
(`US-21`), money must stay exact decimal (`NFR-02`), and adding a pricing model must not
edit the payment flow or the catalog (`NFR-05`). The catalog owns service codes; the fees
module must not take a database dependency on catalog rows.

## 2. Code before (without the pattern)

The first sketch put the whole fee table in a conditional inside `FeeService`:

```java
Money fee;
switch (service.getType()) {
    case ELECTRICITY, WATER -> fee = egp("2.50");
    case MOBILE -> {
        Money pct = amount.multiply(new BigDecimal("0.015"));
        fee = pct.compareTo(egp("1.00")) < 0 ? egp("1.00") : pct;
    }
    case INTERNET -> fee = amount.compareTo(egp("200.00")) <= 0 ? egp("2.00") : egp("4.00");
}
if (promotionActive()) {
    fee = Money.ZERO; // where does the base rule come back from after the window?
}
// and the same if/else is copied into the admin preview endpoint
```

Problems:
- Every new fee model edits two services.
- Admin changes only work after a release because the values are in code.
- The promotion branch overwrites the configured rule and has to reconstruct it later.
- A float/double in the percentage path would violate `NFR-02`.

## 3. AI prompt and answer

**Tool:** DeepSeek V4.1 Flash (OpenCode), Sprint 1. Prompt adapted from the session in
`docs/prompt-log.md`:

> "Implement Sprint 1 for Member 1: accounts (registration, login, verification, role
> management), a ledger-backed wallet (top-up, hold, capture, release, balances, history)
> and the fees module with the Strategy pattern and 40% agent commission. Keep ADR-0001
> module boundaries, add the migrations this needs, and prove it with the ten tests in the
> sprint sheet."

**Answer (summary):** the AI added `V2_4__fees.sql` (`fee_rules`, `fee_promotions`), a
`FeeRule` entity with one nullable parameter group per strategy, `FeeStrategy` plus four
implementations, a registry built from the Spring beans, `FeeService.quote`, and
`CommissionService` for the 40% agent share. The parameters are selected by the strategy
type and validated again by a database `CHECK` constraint.

## 4. Team critique (what review fixed or rejected)

1. **Rejected: fee rules keyed by a catalog service id.** The first draft stored
   `biller_service_id` on `fee_rules`, which made Fees depend on the Catalog module's
   rows and made a fee fixture need a full catalog seed. The final table keys rules by
   normalized `service_code` with no foreign key, preserving `ADR-0003` data ownership and
   matching the catalog's `services.code` by contract only.
2. **Fixed: money history stored as JSON numbers.** The change-log snapshot first wrote
   amounts with numeric JSON values, so reading history back converted 2.50 to a floating
   point value. The snapshot now stores every money field as a decimal string and
   `FeeAdminService` reads it as text; `Money` (scale 2, `HALF_UP`) remains the only
   money type at runtime.
3. **Fixed: commission was created out of thin air.** The wallet design credited the full
   fee to PayLink and then credited the agent's 40% on top, creating 1.00 EGP per 2.50 EGP
   fee. The final ledger pays the agent from PayLink's wallet via `COMMISSION_PAYOUT`, and
   `CommissionService.commission(fee)` derives the share from the fee once; a zero-fee
   promotion pays zero commission.
4. **Rejected: promotion as a stored replacement rule.** A separate `PROMOTION` strategy
   type that overwrites a rule or replaces its parameters would lose the base fee after
   the window. `PromotionFeeStrategy` is a small decorator that delegates its type and
   returns the override only while `FeeService` finds an active window, so the base row
   stays untouched.
5. **Kept from review: percentage maths goes through `Money`.** `PercentageFeeStrategy`
   multiplies using `Money.percentage` (single `HALF_UP` rounding to piasters) and
   compares against the configured minimum; the threshold in `TieredFeeStrategy` includes
   the boundary (`<= 200.00` is 2.00).

## 5. Final code

```java
public interface FeeStrategy {
    FeeStrategyType type();
    Money calculate(FeeRule rule, Money amount);
}

@Component
public class PercentageFeeStrategy implements FeeStrategy {
    public FeeStrategyType type() { return FeeStrategyType.PERCENTAGE; }
    public Money calculate(FeeRule rule, Money amount) {
        Money percentageFee = amount.percentage(rule.getPercentage());
        Money minimum = new Money(rule.getMinFee());
        return percentageFee.isGreaterThan(minimum) ? percentageFee : minimum;
    }
}

public class PromotionFeeStrategy implements FeeStrategy {       // Decorator of the base rule
    private final FeeStrategy delegate;
    private final Money override;

    public Money calculate(FeeRule rule, Money amount) { return override; }
    public FeeStrategyType type() { return delegate.type(); }
}
```

`FeeService` chooses by the rule, then wraps it if a campaign window is active:

```java
FeeRule rule = rules.findByServiceCode(code).orElseThrow(() -> new UnknownServiceException(serviceCode));
FeeStrategy strategy = strategies.forRule(rule);
List<FeePromotion> active = promotions.findActive(code, Instant.now(clock));
Money fee = active.isEmpty()
        ? strategy.calculate(rule, amount)
        : new PromotionFeeStrategy(strategy, new Money(active.get(0).getFeeOverride())).calculate(rule, amount);
return new FeeQuote(code, amount, fee, commissions.commission(fee));
```

The registry is a Spring factory, not a `switch`:

```java
@Component
public class FeeStrategyRegistry {
    private final Map<FeeStrategyType, FeeStrategy> byType;
    public FeeStrategyRegistry(List<FeeStrategy> strategies) {
        this.byType = strategies.stream().collect(
                Collectors.toUnmodifiableMap(FeeStrategy::type, Function.identity()));
    }
    public FeeStrategy forRule(FeeRule rule) { ... }
}
```

`FeeAdminService` validates the whole shape of a rule (`validate(...)`) before saving and
records old/new snapshots in `fee_rule_changes` with the admin actor id, so `US-21` is
auditable.

## 6. Tests that pin it down

- `FeeStrategyTest`: pure unit tests for fixed, percentage minimum/above, tiered boundary,
  and promotion override.
- `FeeServiceTest`: seeded `fee_rules` values for all four services, a promotion window
  making a service free, and zero commission on a zero fee.
- `FeeAdminServiceTest`: invalid shape/negative values rejected, valid changes saved with
  change history and actor.
- `WalletServiceImplTest`: the 40% commission is moved from PayLink to the agent, never
  minted.
- JaCoCo line coverage gate (`>70%`) runs in `mvn verify` and CI for every test run.
