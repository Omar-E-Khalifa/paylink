# PayLink Design Pattern Catalogue (`P2-03`)

PayLink uses **5 core design patterns** (plus **Command** for `Unknown` payment re-query) to isolate volatility, enforce module boundaries (`ADR-0001`), and keep money-correctness rules testable.

## Pattern-to-Folder Mapping

| Pattern | Module / Folder | Key Classes / Interfaces | Problem Solved | Doc |
|---|---|---|---|---|
| **Strategy** | `src/main/java/com/uni/paylink/fees/strategy/` | `FeeStrategy`, `FixedFeeStrategy`, `PercentageFeeStrategy`, `TieredFeeStrategy`, `PromotionFeeStrategy`, `FeeStrategyRegistry` | Swappable fee calculation rules (fixed, percentage, tiered, promo) driven by `fee_rules` config (`FR-16`) | `docs/patterns/strategy-fees.md` *(M1)* |
| **Chain of Responsibility** | `src/main/java/com/uni/paylink/fraud/` | `FraudCheckService`, fraud rule chain (`BlockedAccount`, single limit, daily limit, velocity) | Composable pre-hold fraud pipeline with clear rejection reasons (`FR-18`, `FR-19`) | `docs/patterns/chain-fraud.md` *(M1)* |
| **Adapter & Factory** | `src/main/java/com/uni/paylink/integration/service/` | `BillerAdapter`, `BillerAdapterRegistry`, `ElectroCoAdapter`, `AquaCoAdapter`, `TopUpNetAdapter`, `NetCoAdapter` | Hides REST/JSON, SOAP/XML, and async callback protocols behind one port; absorbs ElectroCo v2 (`HC-08`, `BL-05`) | `docs/patterns/adapter-factory-billers.md` *(M2)* |
| **State** | `src/main/java/com/uni/paylink/payment/entity/` | `Payment`, `PaymentState`, `BillerOutcome`, `OutcomeEffect` | Enforces §2.5 payment lifecycle transitions; prevents illegal moves from final states (`FR-11`) | `docs/patterns/state-payment.md` *(M2)* |
| **Observer** | `src/main/java/com/uni/paylink/` + `notification/service/` + `notification/messaging/` | `EventPublisher`, `PaymentEvent`, `SpringEventPublisher`, `PaymentNotificationListener`, `RabbitEventPublisher`, `RabbitPaymentEventListener` | Decouples payment completion/failure from SMS/Email/Push delivery and enables RabbitMQ evolution (`HC-05`, `ADR-0004`) | [observer-notifications.md](observer-notifications.md) *(M3)* |
| **Command** *(extra)* | `src/main/java/com/uni/paylink/payment/service/` | `PaymentCommand`, `RequeryUnknownPayment`, `StopWaitingForBiller`, `UnknownPaymentRequeryJob` | Encapsulates scheduled `Unknown` payment resolution at 1m/5m/15m intervals (`FR-13`, `HC-02`) | — |
