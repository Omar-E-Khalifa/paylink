# Design Pattern Note — Observer (Payment Events & Notifications)

- **Owner:** Member 3 (Notifications & Event Bus)
- **Location:** `com.uni.paylink` (`EventPublisher`, `PaymentEvent`, `PaymentCompletedEvent`, `PaymentFailedEvent`), `com.uni.paylink.notification.service` (`SpringEventPublisher`, `PaymentNotificationListener`, `NotificationService`) and `com.uni.paylink.notification.messaging` (`RabbitEventPublisher`, `RabbitPaymentEventListener`, `PaymentEventCodec`, `RabbitEventConfiguration`)
- **Requirements:** `FR-22`, `FR-23`, `HC-05`, `P2-03`, `P2-04`, `ADR-0002`, `ADR-0004`

---

## 1. Problem

When a bill payment completes or fails, PayLink must send SMS, Email, and Push notifications (`FR-22`). However:
1. **Failure isolation (`HC-05`):** If the SMS gateway is down or slow, the payment itself must **still complete**; the notification is retried 3 times and marked `UNDELIVERED`.
2. **Module boundaries (`ADR-0001`, `ADR-0002`):** `payment` must not import `notification` internals, and `notification` must not create a circular dependency back to `payment`.
3. **Broker evolution (`P2-04`):** Notifications start in-process and evolve onto RabbitMQ (`ADR-0004`) without rewriting `PaymentService`.

---

## 2. Code Before (Direct Coupling Anti-Pattern)

If `PaymentService` called `NotificationService` directly inside `@Transactional`:

```java
// Anti-pattern: tight coupling + shared transaction
@Transactional
public PaymentView payBill(PayBillRequest request) {
    // ... hold funds, call biller, capture ...
    notificationService.sendPaymentCompleted(payment); // Blocks or rolls back payment if SMS fails!
    return PaymentView.of(payment);
}
```

**Why this fails:**
- `payment` depends directly on `notification`, while `notification` needs payment details (cycle risk).
- An uncaught exception from the SMS gateway can roll back the `COMPLETED` payment transaction.
- Swapping in RabbitMQ later requires editing `PaymentService`.

---

## 3. AI Prompt & Answer

**Prompt used:**
> "In our Spring Boot modular monolith, `PaymentService` needs to trigger SMS/Email/Push notifications on payment completion or failure without failing the payment if SMS is down, and we need to swap in RabbitMQ later. How should we structure the Observer pattern?"

**AI's initial suggestion:**
- Define `EventPublisher` and `PaymentCompletedEvent` inside `com.uni.paylink.notification.service`.
- Have `PaymentService` inject `NotificationService`'s `EventPublisher` and publish events with Spring's `@EventListener`.

---

## 4. Team Critique (Rejected / Fixed Suggestions)

We rejected and fixed **two** flaws in the AI's initial suggestion:
1. **Package cycle (`ADR-0001` / `ADR-0002`):** Placing `EventPublisher` and `PaymentCompletedEvent` inside `notification/service` forces `payment` to import `notification`, while `notification` (or future consumers) would form a dependency cycle.
   - **Fix:** Moved `EventPublisher`, `PaymentEvent` (`sealed interface`), `PaymentCompletedEvent`, and `PaymentFailedEvent` into the root shared kernel `com.uni.paylink`, enforced by `ModuleBoundaryTest.sharedKernelDoesNotImportAnyModule()`.
2. **Pre-commit event firing:** Plain `@EventListener` runs synchronously *inside* the caller's transaction—meaning a rolled-back payment would still trigger a "Payment Completed" SMS.
   - **Fix:** Used `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)` on `PaymentNotificationListener` (and `TransactionSynchronization.afterCommit()` in `RabbitEventPublisher`), paired with `Propagation.REQUIRES_NEW` and idempotency (`UNIQUE (payment_id, event_type, channel)` in `V2_9`) inside `NotificationService`.

---

## 5. Final Code

1. **Shared-kernel Subject/Port (`com.uni.paylink`):**
   - `EventPublisher#publish(PaymentEvent)`
   - `sealed interface PaymentEvent permits PaymentCompletedEvent, PaymentFailedEvent`
2. **In-Process Observer (`notification/service`):**
   - `SpringEventPublisher` (active by default, no broker needed) delegates to Spring's `ApplicationEventPublisher`.
   - `PaymentNotificationListener` observes `PaymentEvent` at `TransactionPhase.AFTER_COMMIT` and calls `NotificationService.handlePaymentEvent(event)` in `REQUIRES_NEW`.
3. **RabbitMQ Broker Evolution (`ADR-0004`, active with Spring profile `rabbit`):**
   - `RabbitEventPublisher` (replaces `SpringEventPublisher` under `@Profile("rabbit")`, the default in `docker-compose.yml`) publishes a persistent JSON envelope (written by `PaymentEventCodec`) to the direct exchange `paylink.payment.events` with routing keys `payment.completed` and `payment.failed`. If RabbitMQ is unreachable it falls back to the idempotent in-process `NotificationService`, so notifications keep working and the payment response is unaffected.
   - `RabbitEventConfiguration` declares the durable queue `paylink.notifications.payment-events`, bound to both routing keys, with dead-letter exchange `paylink.payment.events.dlx` and queue `paylink.notifications.payment-events.dlq`.
   - `RabbitPaymentEventListener` (`@RabbitListener` on `paylink.notifications.payment-events`, `default-requeue-rejected=false`) decodes the envelope and invokes the exact same `NotificationService.handlePaymentEvent(event)` with 3x configurable retry and `UNDELIVERED` fallback. Malformed messages are rejected to the DLQ instead of looping.
   - Reconciliation can bind its own durable queue to the same exchange without changing `PaymentService` or the event contract.
