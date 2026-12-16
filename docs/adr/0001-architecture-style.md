# ADR-0001 — Architecture style: modular monolith

- **Status:** Accepted — team sign-off on 2026-12-16 (effective for Phase 2)
- **Date:** 2026-12-08
- **Revised:** 2026-12-09 — package shape settled as `<module>/{dto,entity,service}`; the
  `api`/`internal`/`domain` split this record originally proposed was rejected by the team
- **Revised:** 2026-12-10 — `repository` and `exception` added as module-internal packages,
  `PaymentRepository` recorded in `payment/repository` rather than `service`, and the
  `FailureReason` rule stated as a rule instead of a claim about the current code
- **Revised:** 2026-12-13 — identity split from money: the brief's Accounts & Wallet becomes
  `accounts` (users) and `wallet` (wallets, ledger); `controller`, `enums` and `strategy` are
  recorded as module-private packages because Sprint 1 put the REST adapter and the fee
  strategies there. The updated `ModuleBoundaryTest` lands with the Sprint 1 PR.
- **Revised:** 2026-12-16 — shared kernel at `com.uni.paylink` now also holds
  `FraudCheckService` (with nested `Command`/`Decision` records), `EventPublisher`,
  `PaymentEvent`, `PaymentCompletedEvent` and `PaymentFailedEvent`; these contracts import
  no module class so `ModuleBoundaryTest` stays cycle-free
- **Author:** Omar E. Khalifa
- **Deciders:** the whole team (sign-off), architecture lead owns the record
- **Related:** ADR-0002 (module communication), ADR-0003 (data ownership), NFR-04, HC-08,
  TECH-06, TECH-12

## Context

PayLink must run eight modules: Accounts & Wallet, Biller Catalog, Payment Processing, Biller
Integration, Fees & Commissions, Notifications, Fraud Checks and Reconciliation (brief §3.1).
The Sprint 1 implementation splits Accounts & Wallet into `accounts` and `wallet`, and adds a
`platform` package for the cross-cutting audit/settings/outbox services (ADR-0003), so the code
has ten module packages.
The brief asks for "a layered or hexagonal modular monolith" built first in Phase 2, and it
grades modifiability directly: adding a biller must touch only Biller Integration plus
configuration (NFR-04, HC-08).

The constraints that actually shape the choice:

- one team of three, roughly ten working days, one deployable;
- money correctness is graded (NFR-01), so a distributed transaction is not an option;
- Notifications and Reconciliation must later move onto a broker (ADR-0004), so module
  boundaries have to be real *before* that move, not invented during it;
- every line must be explainable at the individual discussion, which rules out architecture
  nobody on the team can defend;
- by the time the shape was decided, two modules had already been written in a flat layered
  layout — Accounts & Wallet was in it and Payment Processing was being refactored into it —
  so a stricter package split would have cost two refactors in the same week the money path
  was being built.

## Decision

Build a **modular monolith**: one Spring Boot artifact, one package per module. Each module
publishes a small surface and treats the rest as private.

Package shape:

```
com.uni.paylink.<module>/
    controller/  inbound REST adapter — module-private
    dto/         published data shapes — what another module may send or receive
    entity/      the domain model and its persistence mapping — module-private
    service/     published behaviour: application services and the outbound ports they use
    repository/  persistence ports and Spring Data interfaces — module-private
    exception/   exceptions thrown inside the module — module-private
    enums/       module-owned enumerations — module-private
    strategy/    module-owned strategy implementations — module-private
```

The core sub-packages exist for every module as it is built; a module that has nothing to put
in one of them simply has no classes there. `repository`, `exception`, `enums`, `strategy` and
`controller` are module-internal support packages and appear when the module needs them. An
exception that leaves its module lives in `service`, never in `exception`.

`controller` was added on 2026-12-13: the inbound web adapter is not published behaviour, so it
must not sit in `service` where another module could import it. `enums` and `strategy` were
added the same day because Sprint 1 placed `UserStatus`, `VerificationLevel` and the fee
pricing classes in them; they are implementation details, not part of the module's surface.
`LedgerEntryType` stays on the ledger aggregate in `wallet/entity` for the same reason. The
published surface remains `service` + `dto`.

**Identity and money are two packages.** The brief groups Accounts & Wallet as one module, but
the Sprint 1 code has two independent packages: `accounts` owns `users` (registration, login,
verification, roles) and `wallet` owns `wallets` and `ledger_entries`. The split is deliberate:
the wallet must not read `users`, or the two packages would form a cycle. `UserType` moved to
the shared kernel, `accounts` calls `WalletService.createWallet(UUID, UserType)` at
registration, and the dependency direction is one-way (`accounts` → `wallet`).

**Where a class goes.** Placement is decided by *who may see it*, not by what it inherits
from:

| Class | Package | Why |
|---|---|---|
| `User` | `accounts/entity` | identity aggregate; only Accounts writes it |
| `UserStatus`, `VerificationLevel` | `accounts/enums` | module-owned enums; `UserView` exposes their names as strings |
| `UserRepository` (the port) | `accounts/repository` | persistence port owned by Accounts |
| `AccountService` | `accounts/service` | published behaviour: registration, login and role management |
| `Payment`, `PaymentStatus`, `PaymentStatusHistory` | `payment/entity` | aggregate and its value types; nothing outside Payment Processing may touch them |
| `PaymentRepository` (the port) | `payment/repository` | persistence port; the owning module sees it, no other module can |
| `BillerAdapter`, `BillerAdapterRegistry`, `BillerCallbackHandler` | `integration/service` | the surface Payment Processing calls |
| `BillerPaymentRequest`, `BillerResult`, `FailureReason` | `integration/dto` | shapes that cross the boundary; `Payment`'s failure API takes a code and a message, and the payment service maps `FailureReason` into them (ADR-0002) |
| `LedgerEntryType` | `wallet/entity` | ledger value type on the aggregate; `LedgerEntryView` exposes its name as a string |
| `FixedFeeStrategy`, `PercentageFeeStrategy`, `TieredFeeStrategy` | `fees/strategy` | pricing implementations; the module exposes `FeeService`, not the classes |
| `Money` | `com.uni.paylink` | shared kernel: a value type used by wallet and payment alike, so it belongs to no module |
| `UserType` | `com.uni.paylink` | shared kernel: accounts stores it, wallet copies it, security turns it into an authority; putting it in either module would create a cycle |
| `FraudCheckService` (`Command`, `Decision`) | `com.uni.paylink` | shared kernel port: payment calls it synchronously before holding funds, fraud implements it, and nested records use only JDK types plus `Money` so neither module imports the other's DTOs |
| `EventPublisher`, `PaymentEvent`, `PaymentCompletedEvent`, `PaymentFailedEvent` | `com.uni.paylink` | shared kernel event contract: payment publishes and notifications subscribes without either module importing the other (ADR-0002) |
| REST controller of a module | `<module>/controller` | a thin web adapter over that module's own services; no other module imports it |

**Naming rule for persistence.** `entity` holds both the pure model and its mapping, so the
two are separated by name: `Payment` stays annotation-free and unit-testable without Spring,
and the JPA class beside it is `PaymentJpaEntity`. Spring Data repositories and the ports that
wrap them live in `repository`, module-private for the same reason `entity` is.

**Module names** map to the brief as follows:

| Brief §3.1 | Package |
|---|---|
| Accounts & Wallet | `accounts` (identity, `users`) + `wallet` (money, `wallets`, `ledger_entries`) |
| Biller Catalog | `catalog` |
| Payment Processing | `payment` |
| Biller Integration | `integration` |
| Fees & Commissions | `fees` |
| Notifications | `notification` |
| Fraud Checks | `fraud` |
| Reconciliation | `reconciliation` |
| Platform (audit, settings, outbox) | `platform` |

`platform` is the tenth package: the brief's eight modules become nine packages after the
identity/money split, and `platform` is the cross-cutting tenth. `audit_log`,
`system_settings` and `event_outbox` are infrastructure (ADR-0003), and a feature module must
not own them. `AuditService` is called by the feature modules; `platform` depends on no feature
module.

`web`, `config` and `security` are shared infrastructure packages, not modules. `config` wires
the security filter chain, OpenAPI and the clock; `security` issues and validates JWTs and
defines `AuthenticatedUser`; `web` holds `CurrentUser` and the shared `ApiError`. They sit at
the application edge, depend on no feature module, and the module rules below do not apply to
them.

**Boundary rules**, automated in `ModuleBoundaryTest` rather than trusted to review (TECH-12):

1. A module's `entity`, `repository`, `exception`, `enums`, `strategy` and `controller` packages
   may be referenced only from inside that module.
2. There are no dependency cycles between modules.

Two further rules follow from these and are enforced by review:

3. A module may depend on another module's `service` and `dto`. Never its `entity`,
   `repository`, `exception`, `enums`, `strategy` or `controller`.
4. A module's own root package stays empty; a class belongs in `dto` or `service` if another
   module may see it, and in `entity`, `repository`, `exception`, `enums`, `strategy` or
   `controller` if it may not. The only classes allowed at the repository root
   `com.uni.paylink` are the shared kernel (`Money`, `UserType`, `FraudCheckService`,
   `EventPublisher`, `PaymentEvent` and its permitted subtypes), and none of them may import
   a module package.

Rules 1 and 2 are the only ones expressible as a cheap ArchUnit check; rule 3 is the same
statement as rule 1 applied to the module-private packages; rule 4 is what keeps rule 3
checkable. The test's module list includes `accounts`, the extra private packages and
`platform`.

## Options considered

| Option | Pros | Cons |
|---|---|---|
| **A. Classic layered monolith** — packages by technical layer (`controller`, `service`, `repository`) | Simplest to start; universally understood; least ceremony | Boundaries are conventions only; any service can reach any repository; NFR-04 and HC-08 become unprovable claims; the later broker evolution has nothing to attach to |
| **B. Modular monolith, strict `api`/`internal`/`domain` split** | "Private to the module" is a compile-time fact; the `api` package is exactly the cut line for a later extraction | Two modules were already in a different layout, so adopting it meant refactoring both mid-sprint; needs a fourth folder whose purpose (`domain` vs `entity`) every reviewer must learn; the strictness buys extraction-readiness this schedule does not use |
| **C. Modular monolith, layered names `dto`/`entity`/`service`** ← **chosen** | Instead of `internal` it uses the layout the wallet module already had, so no refactor for one module and one for the other; names need no explanation; the `entity`, `repository` and `exception` rules recover most of what `internal` guarantees | Nothing prevents cross-module access at compile time — the folder name alone is not a boundary; `entity` must hold both the model and the mapping, which invites annotating the aggregate itself; the published surface (`service` + `dto`) is wider than an `api` package would be |
| **D. Microservices** — one service per module | Independent deploy and scaling; strongest isolation | Eight services plus a broker plus eight Dockerfiles; money flows need sagas or distributed transactions (NFR-01 at risk); operational cost dwarfs a ten-day build; the brief grades modifiability, not horizontal scale |
| **E. Multi-module Maven build** — one Maven module per package | Boundaries enforced by the compiler, stronger than ArchUnit | Build and dependency-management friction for evidence ArchUnit already provides; slows the edit-compile loop |

Options B and C differ in *how a module hides its internals*, not in the architectural
decision: both are one deployable, one package per module, dependencies only through the
module's published surface. What changes is whether "private" is a compile-time fact or a
folder name plus a rule.

## Consequences

**Positive**

- NFR-04 and HC-08 become testable: `ModuleBoundaryTest` fails the build if Payment
  Processing reaches into the wallet's ledger entities or another module's internals.
- One deployable, one database, one transaction boundary — money correctness stays simple.
- The shape is the one the team is already writing, so it costs no second refactor of files
  that are being edited this week, and no explanation overhead in review.
- ADR-0004 can extract two modules later by moving packages behind a broker, not by rewriting
  them, and the module-private packages are the line the cut follows.

**Negative — what we gave up**

- **There is no compile-time marker for "private".** With `api`/`internal` the compiler
  enforces the boundary; here `entity`, `repository`, `exception`, `enums`, `strategy` and
  `controller` are private only because a rule says so. Without the rule this ADR describes a
  convention, not an architecture. The mitigation is that the rule exists from Sprint 0, before
  there is any code to break it.
- `entity` holds two kinds of thing: the pure aggregate and its JPA mapping. The obvious next
  mistake is annotating `Payment` with `@Entity` "since it is in `entity` anyway", which makes
  the state machine untestable without a database. Mitigated by the `PaymentJpaEntity` naming
  rule above, which is visible in every diff.
- The published surface is larger than a strict `api` package would be: everything in
  `service` is importable by every other module. Discipline, not structure, keeps it small.

**Neutral**

- "Modular monolith" is not "no architecture". The boundary is the package plus the rule that
  guards it; remove the rule and this ADR is no longer true.
- The published split inside a module is `dto` + `service`; `repository`, `exception`, `enums`,
  `strategy` and `controller` are the module-internal packages added between 2026-12-10 and
  2026-12-13. Any further folder (`web`, `event`) is added to this ADR first.

**Revisit if** a module needs extraction, or if review keeps catching cross-module `entity`,
`repository`, `exception`, `enums`, `strategy` or `controller` imports, or if a module's
`service` package grows past what one person can hold in mind. The migration to
`api`/`internal`/`domain` is a `git mv` plus an import rewrite plus this ADR — an hour of
mechanical work, not a redesign, which is why this is a cheap decision to get wrong.

## Open points

- The pattern catalogue (brief §4 item 3) is a separate document. This ADR says *where modules
  live*; the catalogue says *which pattern solves which problem*. They must not duplicate each
  other.
- Where the inbound web adapter lives is settled above (`<module>/controller`, 2026-12-13). A
  module that grows several adapters proposes another sub-package as an amendment to this ADR,
  not a silent decision; `controller` never becomes a second published surface.
