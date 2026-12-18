# PayLink Design Pattern Catalogue (`P2-03`)

PayLink uses **5 core design patterns** (plus **Command** for `Unknown` payment re-query) to isolate volatility, enforce module boundaries (`ADR-0001`), and keep money-correctness rules testable.

## Pattern-to-Folder Mapping

| Pattern | Module / Folder | Key Classes / Interfaces | Problem Solved | Doc |
|---|---|---|---|---|
| **Strategy** | `src/main/java/com/uni/paylink/fees/strategy/` + `fees/service/` | `FeeStrategy`, `FixedFeeStrategy`, `PercentageFeeStrategy`, `TieredFeeStrategy`, `PromotionFeeStrategy`, `FeeStrategyRegistry` | Swappable fee pricing models (fixed, percentage, tiered, promotion decorator) driven by `fee_rules` / `fee_promotions` config (US-19, US-20, US-21, NFR-02) | [strategy-fees.md](strategy-fees.md) *(M1)* |
| **Chain of Responsibility** | `src/main/java/com/uni/paylink/fraud/service/` | `FraudCheckService` (root port), `FraudRule`, `FraudChain`, `BlockedAccountRule`, `VelocityRule`, `DailyLimitRule` | Composable pre-hold fraud pipeline with clear rejection reasons and no funds held on denial (US-24, US-27, US-31) | [chain-fraud.md](chain-fraud.md) *(M1)* |
| **Adapter & Factory** | `src/main/java/com/uni/paylink/integration/service/` | `BillerAdapter`, `BillerAdapterRegistry`, `ElectroCoAdapter`, `AquaCoAdapter`, `TopUpNetAdapter`, `NetCoAdapter` | Hides REST/JSON, SOAP/XML, async callback and batch protocols behind one port; absorbs ElectroCo v2 (`HC-08`, `NFR-05`) | [adapter-factory-billers.md](adapter-factory-billers.md) *(M2)* |
| **State** | `src/main/java/com/uni/paylink/payment/entity/` | `Payment`, `PaymentStatus`, `PaymentState`, `BillerOutcome`, `OutcomeEffect` | Enforces brief §2.5 payment lifecycle transitions; prevents illegal moves from final states (`US-12`, `HC-02`, `HC-06`) | [state-payment.md](state-payment.md) *(M2)* |
| **Observer** | `com.uni.paylink` + `notification/service/` + `notification/messaging/` | `EventPublisher`, `PaymentEvent`, `SpringEventPublisher`, `PaymentNotificationListener`, `RabbitEventPublisher`, `RabbitPaymentEventListener` | Decouples payment completion/failure from SMS/Email/Push delivery, retries failed channels, and enables RabbitMQ evolution (`US-22`, `US-23`, `HC-05`, `ADR-0004`) | [observer-notifications.md](observer-notifications.md) *(M3)* |
| **Command** *(extra)* | `src/main/java/com/uni/paylink/payment/service/` | `PaymentCommand`, `RequeryUnknownPayment`, `StopWaitingForBiller`, `UnknownPaymentRequeryJob` | Encapsulates scheduled `Unknown` payment resolution at 1m/5m/15m intervals (US-16, `HC-02`) | covered in [state-payment.md](state-payment.md) |
