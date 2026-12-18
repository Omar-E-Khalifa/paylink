# State: what a biller's answer means depends on where the payment is

**Where:**
- `payment/entity`: `Payment`, `PaymentStatus`, `PaymentState`, `BillerOutcome`, `OutcomeEffect`
- `payment/service`: `PaymentService`, `UnknownPaymentRequeryJob`, `RequeryUnknownPayment`, `StopWaitingForBiller`

**Author:** Youssef Ibrahim (Member 2)

**Requirements:** brief 2.5 (life cycle), US-10 to US-17, FR-13, HC-02, HC-03, HC-06, A-11

## 1. Problem

Every payment is in exactly one of eight states, and the brief allows only these moves:

```
INITIATED -> FUNDS_HELD -> SENT_TO_BILLER -> COMPLETED
INITIATED -> REJECTED                      (fraud, insufficient funds)
SENT_TO_BILLER -> FAILED -> REFUNDED
SENT_TO_BILLER -> UNKNOWN -> COMPLETED | FAILED
```

The same answer from a biller means different things depending on the state:

| Biller says | Payment is SENT_TO_BILLER | Payment is UNKNOWN | Payment is COMPLETED / REFUNDED |
|---|---|---|---|
| paid | complete, capture the hold | complete, capture the hold | duplicate: ignore and log (HC-06) |
| refused | fail, release, refund (HC-03) | fail, release, refund | ignore and log |
| no answer | **Unknown, keep the money held** (HC-02) | still Unknown: count the attempt | ignore |
| accepted, answer later | wait for the callback | wait | ignore |

Getting one cell wrong costs money:
- Refunding on "no answer" can pay the bill and refund the customer too.
- Capturing on a duplicate callback charges twice.

## 2. Code before (without the pattern)

This is the shape the pattern replaces, sketched for comparison; it was never merged.

```java
void onBillerResult(Payment p, BillerResult r) {
    if (r.status() == SUCCESS) {
        if (p.getStatus() == SENT_TO_BILLER || p.getStatus() == UNKNOWN) { capture(p); p.setStatus(COMPLETED); }
        else if (p.getStatus() == COMPLETED) { /* duplicate? */ }
    } else if (r.status() == FAILED) {
        if (p.getStatus() != COMPLETED) { release(p); p.setStatus(REFUNDED); }   // skips FAILED, refunds UNKNOWN too early?
    } else if (r.status() == TIMEOUT) {
        p.setStatus(UNKNOWN);                                                  // even if already COMPLETED
    }
    // ... the same if/else again in the callback handler and in the re-query job
}
```

The problems:
- The rules are spread over three callers (direct answer, callback, re-query).
- Each caller can forget a state.
- `setStatus` skips the transition table.

## 3. AI prompt and answer

**Tool:** Claude Opus 5.5 (claude.ai), Phase 2 Day 1. The prompt was in Egyptian Arabic; this is a faithful translation.

> **Prompt:** "I'm Member 2. Do my Day 1 tasks from the checklist: `PaymentService` with the State pattern and TDD: Fraud → Hold → Biller → Capture/Release/Unknown, idempotency keys, the section 2.5 transitions, TopUpNet callbacks with deduplication. Failing test commit first, then code, then refactor. Don't do anything that conflicts with the assignment or the ADRs."

> **Answer (summary):** The AI kept `PaymentStatus` as the only table of allowed transitions. It added a `PaymentState` object per group of states that decides what a `BillerOutcome` means and returns an `OutcomeEffect` (CAPTURE, RELEASE, KEEP_HOLD, WAIT, IGNORED). `PaymentService` performs that effect on the wallet.
>
> It also split the flow into two transactions around the biller call, so a 10 s timeout holds no database connection, with optimistic locking between writers. It delivered three commits: failing tests, implementation, refactor.

## 4. Critique (what review changed)

1. **The aggregate must not import integration types.** ADR-0002 says `Payment` must not know `BillerResult`. The service now translates it into `BillerOutcome`, a payment-owned type, before the state sees it.
2. **One transition table, not two.** A class per status that also listed its allowed next states would copy `PaymentStatus.ALLOWED`. Review kept the table in one place: the state objects only choose which allowed move an answer means, and every move still goes through `transitionTo`/`fail`, which checks the table.
3. **A callback is a claim, not a fact.** The TopUpNet callback endpoint has no user token. A comment in `SecurityConfig` already said callbacks were confirmed by a status query before the code did it. The code now does it: a finished payment ignores the callback and logs once; otherwise the biller's status query decides.
4. **A test mock replaced the service.** `PaymentService` first implemented the callback port itself, so a test's `@MockitoBean BillerCallbackHandler` replaced the whole service bean. The port moved to a small `PaymentCallbackListener`.
5. **Re-query times.** The checklist said "intervals" of 1, 5 and 15 minutes; the brief says "after 1, 5 and 15 minutes". The brief wins: the times count from the moment the payment became Unknown (1, 5, 15, not 1, 6, 21). After the third attempt the money stays held for reconciliation.

## 5. Final code

```java
interface PaymentState {                                  // State
    OutcomeEffect onBillerOutcome(Payment payment, BillerOutcome outcome, TransitionSource source);

    static PaymentState of(PaymentStatus status) {
        return switch (status) {
            case SENT_TO_BILLER -> AwaitingBiller.INSTANCE;
            case UNKNOWN -> AwaitingConfirmation.INSTANCE;
            case COMPLETED, FAILED, REFUNDED, REJECTED -> Finished.INSTANCE;
            case INITIATED, FUNDS_HELD -> NotSent.INSTANCE;   // a biller answer here is a bug
        };
    }
}

final class AwaitingBiller implements PaymentState {      // SENT_TO_BILLER
    public OutcomeEffect onBillerOutcome(Payment p, BillerOutcome o, TransitionSource s) {
        return switch (o.kind()) {
            case CONFIRMED -> p.complete(o, s);               // -> COMPLETED, CAPTURE
            case REFUSED -> p.refuse(o, s);                   // -> FAILED, RELEASE
            case NO_ANSWER -> { p.transitionTo(UNKNOWN, s, "No answer..."); yield KEEP_HOLD; }
            case ACCEPTED -> { p.rememberBillerReference(o.billerReference()); yield WAIT; }
        };
    }
}

final class Finished implements PaymentState {            // HC-06: late or repeated answers
    public OutcomeEffect onBillerOutcome(Payment p, BillerOutcome o, TransitionSource s) {
        return OutcomeEffect.IGNORED;
    }
}
```

The context (`Payment`) delegates; the service only performs the effect:

```java
public OutcomeEffect applyBillerOutcome(BillerOutcome outcome, TransitionSource source) {
    return PaymentState.of(status).onBillerOutcome(this, outcome, source);
}

switch (payment.applyBillerOutcome(outcome, source)) {
    case CAPTURE -> wallets.capture(payment.getId(), settlementOf(payment), SYSTEM_ACTOR_ID);
    case RELEASE -> { wallets.release(payment.getId(), SYSTEM_ACTOR_ID); payment.markRefunded("Hold released"); }
    case KEEP_HOLD -> payment.scheduleRetry(nextRequeryAt(payment, now));
    case WAIT, IGNORED -> { }
}
```

The same `applyBillerOutcome` serves all three ways an answer arrives:
- the direct answer;
- the confirmed TopUpNet callback;
- the re-query job.

The re-query job is itself a small Command pattern: `UnknownPaymentRequeryJob` builds a `RequeryUnknownPayment` or `StopWaitingForBiller` command per due payment and runs each on its own, so one broken payment is logged and the others continue.

## 6. Tests that pin it down

- `PaymentStateTest`: every cell of the table in section 1.
- `PaymentServiceTest`: the whole flow with real balances in memory.
- `UnknownPaymentRequeryJobTest`: 1, 5 and 15 minutes on a test clock; A-11 (no callback means Unknown).
- `HardCasesTest`: HC-01, HC-02, HC-03, HC-06 and resilience through the HTTP API on PostgreSQL.
