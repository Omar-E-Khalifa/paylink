# ADR-0001 — Architecture style: modular monolith

- **Status:** Proposed — pending team sign-off at the Sprint 0 review
- **Date:** 2026-12-08
- **Author:** Omar E. Khalifa
- **Deciders:** the whole team (sign-off), architecture lead owns the record
- **Related:** ADR-0002 (module communication), ADR-0003 (data ownership), NFR-04, HC-08, TECH-06, TECH-12

## Context

PayLink must run eight modules: Accounts & Wallet, Biller Catalog, Payment Processing, Biller Integration, Fees & Commissions, Notifications, Fraud Checks and Reconciliation (brief §3.1). The brief asks for "a layered or hexagonal modular monolith" built first in Phase 2, and it grades modifiability directly: adding a biller must touch only Biller Integration plus configuration (NFR-04, HC-08).

The constraints that actually shape the choice:

- one team of three, roughly ten working days, one deployable;
- money correctness is graded (NFR-01), so a distributed transaction is not an option;
- Notifications and Reconciliation must later move onto a broker (ADR-0004), so module boundaries have to be real *before* that move, not invented during it;
- every line must be explainable at the individual discussion, which rules out architecture nobody on the team can defend.

## Decision

Build a **modular monolith**: one Spring Boot artifact, one package per module. Each module exposes a deliberately small public surface and hides everything else behind it.

Package shape (convention pending agreement with M2 — see Consequences):

```
com.uni.paylink.<module>.api       public: services, DTOs, domain events, ports
com.uni.paylink.<module>.internal  hidden: entities, repositories, adapters
com.uni.paylink.<module>.domain    aggregates and value objects, where they exist
```

Inside a module the code is layered: inbound adapter (web) → application service → domain → persistence. At the outer edges the code is hexagonal: a port plus an adapter, which is how each biller is isolated (ADR-0002, HC-08).

Three rules, enforced by ArchUnit in CI rather than by review (TECH-12):

1. `internal` may be referenced only from inside its own module.
2. A module may depend only on another module's `api`.
3. There are no dependency cycles between modules.

## Options considered

| Option | Pros | Cons |
|---|---|---|
| **A. Classic layered monolith** — packages by technical layer (`controller`, `service`, `repository`) | Simplest to start; universally understood; least ceremony | Boundaries are conventions only; any service can reach any repository; NFR-04 and HC-08 become unprovable claims; the later broker evolution has nothing to attach to |
| **B. Modular monolith** — packages by module, `api`/`internal` split, ArchUnit | Real boundaries at compile time; one deployable; no distributed transactions; the `api` surface is exactly what a later extraction needs | Requires discipline and a maintained ArchUnit rule set; more packages and more deliberate design up front |
| **C. Microservices** — one service per module | Independent deploy and scaling; strongest isolation | Eight services plus a broker plus eight Dockerfiles; money flows need sagas or distributed transactions (NFR-01 at risk); operational cost dwarfs a ten-day build; the brief grades modifiability, not horizontal scale |
| **D. Multi-module Maven build** — one Maven module per package | Boundaries enforced by the compiler, stronger than ArchUnit | Build and dependency-management friction for evidence ArchUnit already provides; slows the edit-compile loop |

## Consequences

**Positive**

- NFR-04 and HC-08 become testable: an ArchUnit rule proves that a new biller touches only Biller Integration.
- One deployable, one database, one transaction boundary — money correctness stays simple.
- ADR-0004 can extract two modules later by moving packages behind a broker, not by rewriting them.

**Negative**

- Every module's public surface has to be designed on purpose; that is slower than letting everything be public.
- ArchUnit rules are code that must be maintained, and a badly written rule gives false confidence.
- The team must resist the shortcut of importing another module's repository "just this once".

**Neutral**

- "Modular monolith" is not "no architecture". The boundary is the package plus the rule that guards it; remove the rule and this ADR is no longer true.

## Open points

- The `domain` vs `service` naming for the public package is still to be agreed with M2. The style decision does not depend on it; only the folder names in this ADR do.
- The pattern catalogue (brief §4 item 3) is a separate document. This ADR says *where modules live*; the catalogue says *which pattern solves which problem*. They must not duplicate each other.
