# ADR-0004: Event bus evolution for Notifications and Reconciliation

- **Status:** Accepted
- **Date:** 2026-12-17
- **Author:** PayLink team (Marwan Haitham / AI draft, reviewed by the team)
- **Deciders:** Omar Essam Khalifa, Marwan Haitham El-Sayed, Youssef Ibrhaim Mohamed
- **Related:** ADR-0002 (module communication), ADR-0003 (data ownership), FR-22, FR-23, FR-26, HC-05

## Context

ADR-0002 chose a hybrid communication style: synchronous calls inside the payment transaction
and asynchronous side effects through `EventPublisher` with `PaymentCompletedEvent` and
`PaymentFailedEvent`. Until now the only implementation was `SpringEventPublisher`, which
delivers events in-process through Spring's `ApplicationEventPublisher`. That kept the modules
decoupled in code, but Notifications and Reconciliation still ran inside the same process and
the same deployment as Payments.

The Phase 2 brief asks for at least Notifications and Reconciliation to evolve through a message
broker (or an equivalent service split) running in Docker Compose, and for an ADR explaining the
choice and the alternatives. The payment path must stay correct if the broker is slow or down:
HC-05 says a notification failure must never fail or roll back a payment. The existing
idempotency rule in `NotificationService` already assumes duplicate delivery.

## Decision

We keep `EventPublisher` as the only publication contract and add a RabbitMQ-backed
implementation (`RabbitEventPublisher`) behind the Spring profile `rabbit`.

- **Default profile:** `SpringEventPublisher` stays active. Local tests and development run with
  no broker, preserving the simple in-process path and all existing tests.
- **`rabbit` profile:** `RabbitEventPublisher` replaces it and `RabbitPaymentEventListener`
  consumes from RabbitMQ. Docker Compose starts RabbitMQ and the application with the `rabbit`
  profile.
- **After-commit dispatch:** The RabbitMQ publisher registers a transaction synchronization and
  sends only after the payment transaction commits. A rolled-back payment never reaches the
  broker. When called outside a transaction the message is sent immediately.
- **Fallback:** If publishing to RabbitMQ throws, the publisher logs the failure and hands the
  event directly to the idempotent `NotificationService`, so notifications still work and the
  payment response is unaffected. This is a best-effort fallback, not a guarantee against a
  crash between commit and publish (see Consequences).
- **Topology:** A durable direct exchange `paylink.payment.events` routes `payment.completed`
  and `payment.failed` to the durable queue `paylink.notifications.payment-events`. That queue
  has a dead-letter exchange (`paylink.payment.events.dlx`) and dead-letter queue
  (`paylink.notifications.payment-events.dlq`); rejected messages are not requeued.
  Reconciliation owns a separate durable queue `paylink.reconciliation.payment-events` bound to
  the same exchange with its own DLX/DLQ, codec and listener (PR #23, `V2_11`), so a competing
  consumer can never steal notification events.
- **Message format:** A small JSON envelope written and read by `PaymentEventCodec` carries the
  explicit event type (`PAYMENT_COMPLETED` or `PAYMENT_FAILED`) plus the event payload. The
  consumer does not rely on Java class names or broker type headers. Messages are persistent and
  carry a message id derived from the payment and outcome.
- **Consumption:** `RabbitPaymentEventListener` decodes the message and calls
  `NotificationService.handlePaymentEvent`. Idempotency remains in the notification service:
  a redelivered event does not create or resend notifications for channels that already have a
  row for that payment and event type. Malformed messages are rejected to the dead-letter queue
  instead of blocking the queue.
- **Configuration:** Broker connection and queue names live in
  `application-rabbit.properties`; `docker-compose.yml` provides the RabbitMQ service, its
  health check, credentials and the profile switch. The classic `spring-boot-starter-rabbitmq`
  starter supplies Spring AMQP 4.2 (`RabbitTemplate`, `@RabbitListener`) for RabbitMQ.

Reconciliation consumes the same exchange through its own durable queue and listener, so it
reacts to payment outcomes without Payments knowing about it.

## Options considered

| Option | Pros | Cons |
|---|---|---|
| **A. Stay in-process (Spring events only)** | Zero infrastructure; fastest local start; no broker to operate | Not a broker or service split as the brief requires; Notifications and Reconciliation cannot scale or deploy independently; events are lost with the process |
| **B. RabbitMQ (chosen)** | Lightweight single container; native AMQP routing (direct exchange, routing keys), durable queues, acknowledgements, dead-lettering and retry support; Spring AMQP integration matches Boot; easy to run and inspect in Compose (management UI) | Another service to operate, monitor and secure; no long retention/replay log; at-least-once delivery means consumers must be idempotent; adds a classic protocol client alongside Boot 4's AMQP 1.0 starter |
| **C. Kafka** | Durable partitioned log with replay and high throughput; good fit if many consumers need history | Much heavier operationally for a Compose demo (KRaft/ZooKeeper, partitions, retention); more concepts for a three-person student team; ordering per partition is irrelevant to our idempotent notification handling; overkill for one to two consumers |

RabbitMQ was chosen because the workload is low-volume domain events with routing and
per-message failure handling, not a streaming log. It is small enough to run in Compose, has a
simple management UI for the demo, and its dead-letter mechanism matches the existing retry
design. The cost is one more broker to operate and a weaker replay story than Kafka.

## Consequences

**Positive**

- Notifications are decoupled from Payments over a real broker while `PaymentService` call
  sites, event records and the `EventPublisher` contract stay unchanged.
- The default profile and all unit/integration tests still run without RabbitMQ;
  `docker compose up` demonstrates the broker path.
- Durable queues, persistent messages and a dead-letter queue make failures visible instead of
  silently dropping messages or requeueing them forever.
- Reconciliation binds its own queue to the same exchange without changing the publisher.

**Negative**

- RabbitMQ is an extra runtime dependency to configure, monitor and secure in Compose.
- Sending happens after commit, outside the database transaction, so there is still no
  transactional outbox: a crash between commit and send loses the broker copy. The fallback
  covers broker errors, not process death. Notifications remain retryable and reconciliation
  will compare against payment records, so the team accepts this gap for Phase 2; a
  transactional outbox is the revisit trigger.
- The broker path is at-least-once; a duplicate delivery can call the notification service
  twice, which is safe only because the service is idempotent and must stay that way.
- The `rabbit` profile adds startup time and a health dependency on RabbitMQ; the app must keep
  starting and serving payments if the broker reconnects later.
- Classic `spring-rabbit` 4.2 is used instead of Boot 4.2's generic AMQP 1.0 starter, because
  the project relies on `RabbitTemplate`, `@RabbitListener` and declarable exchange/queue beans;
  this means two AMQP client stacks are on the classpath.

**Neutral**

- The message envelope duplicates the event type that could be inferred from the payload; the
  explicit type keeps the consumer independent of Java class names and makes dead-letter
  inspection readable.

## Open points

- Add a transactional outbox and publisher confirms if losing an event on process crash
  becomes unacceptable.
- Consider a retry/dead-letter redrive policy for operating the DLQ; for now support inspects
  the DLQ in the RabbitMQ management UI.
