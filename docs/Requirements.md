# PayLink – Requirements (Phase 1)

## 1. Problem Summary

### 1.1 Overview
PayLink is an Egyptian bill-payment and wallet company, similar to Fawry or Vodafone Cash. Customers pay electricity, water, mobile and internet bills from a digital wallet, either in the mobile app or through agents (small shops with a PayLink terminal). PayLink earns money from a small service fee on each payment and pays commission to agents.

### 1.2 The Problem
PayLink holds customers' money, so a mistake is expensive: charging a customer twice, or charging for a payment the biller never received, costs trust and money and may involve regulators. Billers behave very differently (fast REST, slow XML, asynchronous callbacks, daily batch files), and every step of a payment can fail or time out. Management needs a new backend that is correct with money, easy to extend with new billers, and ready for the busiest day of the month.

### 1.3 What the System Must Do
- Let customers register, hold money in a wallet, top it up and pay bills from it.
- Show the bill amount, service fee and total before the customer confirms.
- Reserve (hold) the money before calling the biller, then charge it only after the biller confirms, or release it if the payment fails.
- Treat an unanswered payment as Unknown, never as failed, and refund only when the biller is known not to have received it.
- Charge a customer once even if the same request is sent twice, and never allow a negative balance.
- Calculate fees and agent commissions by configurable rules.
- Notify customers, retry failed notifications, and flag differences with billers' daily settlement files.
- Record every money movement and admin action for audit.

### 1.4 Scope
Backend only (a simple web page or command-line client is enough). Included billers: ElectroCo (REST/JSON), AquaCo (XML) and TopUpNet (asynchronous callbacks). NetCo (daily batch CSV) is optional. In Phase 2 ElectroCo changes its API (v2), so the design must isolate each biller behind its own integration.

---

## 2. Stakeholders

| Stakeholder | Description | Main interest |
|---|---|---|
| Customer | Person who pays bills from a wallet | Fast, correct payments and a safe balance |
| Agent | Shop owner with a PayLink terminal | Pay for customers and earn commission |
| Biller | ElectroCo, AquaCo, TopUpNet, NetCo | Receive payments quickly and correctly |
| Administrator | Manages billers, fees and limits | Change business rules without redeploying |
| Support employee | Handles customer problems | Find a payment, see its history, block or unblock accounts |
| Finance / Auditor | Reviews money records | Correct fees, commissions, reconciliation and audit trail |
| PayLink management | Owns the business | No double charges, new billers added fast, peak-day readiness |
| Regulators | External authority | Safe handling of customers' money |
| SMS / push provider | External service | Messages sent through its API |

---

## 3. Functional Requirements – User Stories

Priorities use MoSCoW: **Must**, **Should**, **Could**. All numeric values (limits, fees, timeouts) are **configuration values**, not hard-coded.

| Module | Stories |
|---|---|
| Accounts & Wallet | US-01 – US-05 |
| Biller Catalog | US-06 – US-08 |
| Payment Processing | US-09 – US-15 |
| Biller Integration | US-16 – US-18 |
| Fees & Commissions | US-19 – US-21 |
| Notifications | US-22 – US-23 |
| Fraud / Reconciliation | US-24, US-25, US-31 |
| Extra stories | US-26 – US-30 |

---

## 3.1 Accounts & Wallet

### US-01: Customer Registration
**Priority:** Must

As a customer, I want to register an account so that I can use PayLink.

- **Given** valid name, phone and email, **when** I register, **then** an account and a wallet with 0.00 EGP are created with verification level Basic.
- **Given** a phone number or email already registered, **when** I register, **then** the system rejects the request with a clear reason.
- **Given** a missing required field, **when** I submit, **then** the system lists the missing fields and creates nothing.

### US-02: View Wallet Balance
**Priority:** Must

As a customer, I want to view my wallet balance so that I know how much money I can spend.

- **Given** I have an account with a wallet, **when** I request my balance, **then** the system returns my available balance and my held balance separately.
- **Given** any balance, **when** it is calculated, **then** it equals the sum of my ledger entries (never an overwritten value).

### US-03: View Transaction History
**Priority:** Must

As a customer, I want to see my transaction history so that I can track my money.

- **Given** I am logged in, **when** I request history, **then** I see my entries with amount, date, type and status, newest first.
- **Given** another customer's wallet ID, **when** I request their history, **then** access is denied.

### US-04: Top Up Wallet
**Priority:** Must

As a customer, I want to top up my wallet by simulated card or agent cash so that I can pay bills.

- **Given** a valid top-up of 100.00 EGP, **when** it is confirmed, **then** my available balance increases by 100.00 and a ledger entry is created.
- **Given** a failed top-up, **when** the result arrives, **then** my balance is unchanged and no credit entry exists.
- **Given** a top-up request with an amount ≤ 0, **when** I submit it, **then** it is rejected.

### US-05: Upgrade to Verified
**Priority:** Should

As a customer, I want to be upgraded to Verified so that my payment limits are higher.

- **Given** a Basic account that completes verification, **when** the upgrade is approved, **then** my daily limit changes from 5,000 EGP to 30,000 EGP.
- **Given** a Basic account, **when** I try to pay above 5,000 EGP in a day, **then** the payment is rejected until I am verified.

---

## 3.2 Biller Catalog

### US-06: Browse Billers and Services
**Priority:** Must

As a customer, I want to see the billers and their services so that I can choose what to pay.

- **Given** active billers exist, **when** I open the catalog, **then** I see them grouped by service type (electricity, water, mobile, internet).
- **Given** a disabled biller, **when** I open the catalog, **then** it is not shown and cannot receive new payments.

### US-07: Required Input Fields and Amount Rules
**Priority:** Must

As a customer, I want to know which details a service needs so that I enter them correctly.

- **Given** I select ElectroCo, **when** I request its fields, **then** the system returns "meter number" as required.
- **Given** I select TopUpNet, **when** I request its fields, **then** the system returns "phone number" as required.
- **Given** a missing required field, **when** I submit an inquiry, **then** the system names the missing field.
- **Given** an amount outside the biller's min/max, **when** I submit, **then** it is rejected with the allowed range.

### US-08: Admin Manages Billers
**Priority:** Must

As an admin, I want to add, edit and disable billers and services so that the catalog stays current.

- **Given** I am an admin, **when** I add a biller with its fields and limits, **then** it appears in the catalog.
- **Given** I disable a biller, **when** customers browse, **then** it disappears, while old payments to it remain visible.
- **Given** a non-admin user, **when** they try to change a biller, **then** the system denies the action.

---

## 3.3 Payment Processing

### US-09: Bill Inquiry with Fee and Total
**Priority:** Must

As a customer, I want to see the bill amount, fee and total before paying so that there are no surprises.

- **Given** meter number 123 with a bill of 350.00 EGP, **when** I inquire, **then** I see amount 350.00, fee 2.50, total 352.50.
- **Given** an invalid meter number, **when** I inquire, **then** I get a clear error and no payment is created.

### US-10: Pay a Bill from Wallet
**Priority:** Must

As a customer, I want to pay a bill from my wallet so that I avoid queues.

- **Given** an available balance of 1,000 EGP and a total of 352.50, **when** I confirm, **then** 352.50 moves from available to held before the biller is called.
- **Given** the biller confirms, **when** the result arrives, **then** the hold becomes a final charge, the fee is credited to PayLink income, and the payment becomes Completed.
- **Given** insufficient balance, **when** I confirm, **then** the payment is Rejected and no biller call is made.
- **Given** an amount below 5 or above 10,000 EGP, **when** I confirm, **then** the payment is rejected with the reason.

### US-11: Idempotent Payment Requests
**Priority:** Must

As a customer, I want repeated requests to charge me once so that slow networks don't cost me double.

- **Given** a payment already created with idempotency key K, **when** the app sends the same key K again, **then** no second charge occurs and the original result is returned.
- **Given** the same key with a different amount, **when** it is received, **then** the system rejects it as a conflict.

### US-12: Payment Life Cycle
**Priority:** Must

As a system owner, I want payments to follow only the allowed states so that money is never in an inconsistent state.

- **Given** a payment in Initiated, **when** fraud checks and funds pass, **then** it moves to FundsHeld; otherwise to Rejected.
- **Given** a payment in Completed, Rejected or Refunded, **when** any state change is attempted, **then** the system refuses (a later customer refund of a Completed payment is a separate Refund record, see US-28 and A-16).
- **Given** a payment in Unknown, **when** it is considered for refund, **then** it is not refunded until it becomes Failed.

### US-13: Failed Payment Releases Funds
**Priority:** Must

As a customer, I want my money back when a bill payment fails so that I don't lose it.

- **Given** AquaCo refuses with an error code, **when** the failure is recorded, **then** the payment becomes Failed, then Refunded, and the hold is released to my available balance.
- **Given** a failed payment, **when** the customer is notified, **then** the message shows a clear reason.
- **Given** the same failure is processed twice, **when** the release runs, **then** the money is returned once only.

### US-14: Concurrent Payments Never Overspend
**Priority:** Must

As a customer, I want my balance never to go negative so that my wallet stays correct.

- **Given** a balance that covers only one payment, **when** two payments arrive at the same moment, **then** one succeeds and the other is Rejected.
- **Given** any outcome, **when** I check my wallet, **then** the available balance is ≥ 0.

### US-15: Support Searches a Payment
**Priority:** Must

As a support employee, I want to find a payment by reference and see its full history so that I can help customers.

- **Given** a valid payment reference, **when** I search, **then** I see all state changes with timestamps, biller reference and ledger entries.
- **Given** an unknown reference, **when** I search, **then** the system says nothing was found.

---

## 3.4 Biller Integration

### US-16: Biller Timeout Becomes Unknown
**Priority:** Must

As a customer, I want slow billers handled safely so that I am not wrongly charged or refunded.

- **Given** ElectroCo answers after 12 seconds, **when** the 10-second timeout passes, **then** the payment becomes Unknown, the money stays held, and I am told it is being processed.
- **Given** an Unknown payment, **when** 1, 5 and 15 minutes pass, **then** the system re-queries the biller (3 attempts), then waits for reconciliation.

### US-17: TopUpNet Async Callbacks
**Priority:** Must

As the system, I want to accept callbacks from TopUpNet so that async payments are finalized.

- **Given** TopUpNet replied "accepted", **when** it later calls back with "success", **then** the payment becomes Completed.
- **Given** a duplicate "success" callback, **when** it arrives, **then** it is ignored and logged, and the payment completes only once.
- **Given** a callback with "failed", **when** it arrives, **then** the payment becomes Failed and the hold is released.

### US-18: Multiple Billers and Easy Extension
**Priority:** Must

As a developer, I want one adapter per biller so that new billers are easy to add.

- **Given** ElectroCo (REST/JSON), AquaCo (XML) and TopUpNet (async), **when** a payment is sent, **then** each is handled through its own adapter behind a common interface.
- **Given** a new biller, **when** it is added, **then** only a new adapter and configuration are needed, with no change to existing modules.
- **Given** one biller is down, **when** customers pay other billers, **then** those payments still work.

---

## 3.5 Fees & Commissions

### US-19: Calculate Service Fees
**Priority:** Must

As a customer, I want fees calculated by clear rules so that I know what I pay.

- **Given** electricity or water, **when** a fee is calculated, **then** it is a fixed 2.50 EGP.
- **Given** a mobile top-up of 50 EGP, **when** a fee is calculated, **then** it is 1.5% with a 1 EGP minimum (1.00 EGP).
- **Given** internet, **when** a fee is calculated, **then** it is 2 EGP up to 200 EGP and 4 EGP above.
- **Given** a promotion period for a chosen biller, **when** a fee is calculated in that period, **then** it is 0.

### US-20: Agent Payment and Commission
**Priority:** Should

As an agent, I want to pay a bill on behalf of a customer and earn commission so that my work is rewarded.

- **Given** a logged-in agent and a customer who gives the agent a confirmation code, **when** the agent submits the payment, **then** the payment is made from the customer's wallet and marked as an agent payment (see A-08).
- **Given** an agent payment without a valid customer confirmation code, **when** it is submitted, **then** it is Rejected and nothing is held.
- **Given** a payment made through an agent with a fee of 2.50, **when** it completes, **then** 1.00 EGP (40%) is credited to the agent's wallet.
- **Given** a failed or rejected payment, **when** the result is recorded, **then** no commission is paid.

### US-21: Admin Edits Fees and Limits
**Priority:** Should

As an admin, I want to change fees and limits without redeploying so that business can adapt quickly.

- **Given** I am an admin, **when** I change a fee or limit value, **then** it applies to new payments and a record of the change is saved.
- **Given** an invalid value (negative, not a decimal), **when** I save, **then** it is rejected.

---

## 3.6 Notifications

### US-22: Completion and Failure Notifications
**Priority:** Must

As a customer, I want an SMS and a push message when a payment completes or fails so that I know the result.

- **Given** a Completed payment, **when** it is recorded, **then** I receive an SMS and push message with the reference and amount.
- **Given** a Failed payment, **when** it is recorded, **then** I receive a message with the reason.
- **Given** an Unknown payment, **when** it is unresolved, **then** I am not told it failed.

### US-23: Notification Retry
**Priority:** Should

As the system, I want failed notifications retried so that messages eventually arrive.

- **Given** the SMS provider is down, **when** a payment completes, **then** the payment still completes.
- **Given** a failed SMS, **when** retried, **then** it is attempted 3 times and then marked undelivered.

---

## 3.7 Fraud & Reconciliation

### US-24: Daily and Single-Payment Limits
**Priority:** Must

As PayLink, I want payments above the limits stopped so that customers and the company are protected.

- **Given** a Basic account that has paid 4,800 EGP today, **when** it tries to pay 300 EGP (total 302.50 with fee), **then** the payment is Rejected for exceeding the 5,000 EGP daily limit and the reason is shown.
- **Given** a Verified account, **when** its total for the day would exceed 30,000 EGP, **then** the payment is Rejected.
- **Given** a bill amount below 5 EGP or above 10,000 EGP, **when** the customer confirms, **then** the payment is Rejected with the allowed range.
- **Given** the fraud checks are a chain of rules, **when** one rule fails, **then** the payment is Rejected with that rule's reason and no funds are held.

### US-25: Daily Reconciliation
**Priority:** Should

As finance, I want to compare PayLink's records with the settlement file so that differences are found.

- **Given** a settlement file that lists a payment PayLink has as Failed, **when** reconciliation runs, **then** the difference appears in the report for support to review.
- **Given** a payment in Unknown that the settlement file lists as received, **when** reconciliation runs, **then** it becomes Completed.
- **Given** a payment in Unknown with no match in the file, **when** reconciliation runs, **then** it becomes Failed and its hold is released (Refunded).

---

## 3.8 Extra Stories

### US-26: Audit Log
**Priority:** Must

As an auditor, I want every money movement and admin action recorded so that I can investigate.

- **Given** any money movement or admin action, **when** it happens, **then** an audit record stores who, when, what and why.
- **Given** any user, **when** they try to edit or delete an audit record, **then** the system denies it.

### US-27: Block and Unblock Account
**Priority:** Should

As a support employee, I want to block or unblock an account so that I can stop suspicious activity.

- **Given** a blocked account, **when** it tries to pay, **then** it is Rejected.
- **Given** an unblock, **when** it is saved, **then** payments work again and the action is audited.

### US-28: Customer Refund Request
**Priority:** Could

As a customer, I want to request a refund of a completed payment so that I can fix a mistake.

- **Given** a Completed payment, **when** I request a refund, **then** a Refund record is created with status Requested and support sees it for approval. The payment itself stays Completed (A-16).
- **Given** support approves, **when** it is processed, **then** the amount returns to my wallet through new ledger entries and the Refund record becomes Processed.
- **Given** the refunded payment was made through an agent, **when** the refund is processed, **then** the agent's 40% commission is taken back from the agent's wallet (A-07).
- **Given** support rejects the request, **when** it is saved, **then** no money moves and the reason is stored.
- **Given** a payment that is not Completed, **when** a refund is requested, **then** the request is refused.

### US-29: Customer Login
**Priority:** Must

As a customer, I want to log in securely so that only I can access my wallet and payments.

- **Given** valid credentials, **when** I log in, **then** the system authenticates me and identifies my verification level.
- **Given** invalid credentials, **when** I log in, **then** the request is rejected without revealing which field was wrong.
- **Given** repeated failed logins reaching the configured threshold, **when** I try again, **then** further attempts are temporarily blocked.

### US-30: Admin Daily Totals
**Priority:** Could

As an admin, I want to see daily totals so that I can follow the business.

- **Given** a date, **when** I request the daily summary, **then** I see the number and value of payments, fees earned, commissions paid and failures, per biller.
- **Given** a non-admin user, **when** they request the summary, **then** access is denied.

### US-31: Velocity Rule and Blocked Accounts
**Priority:** Should

As PayLink, I want rapid-fire payments blocked so that stolen or abused accounts cannot be drained.

- **Given** an account that made 5 payment attempts in 60 seconds, **when** the 6th is attempted, **then** it is Rejected and the account is blocked for 10 minutes.
- **Given** a blocked account (by velocity or by support), **when** it tries to pay, **then** the payment is Rejected with the reason.
- **Given** the 10 minutes have passed, **when** the account tries to pay, **then** the velocity block no longer applies.

---

## 4. Non-Functional Requirements

| ID | Quality | Requirement | How it is measured | Priority |
|---|---|---|---|---|
| NFR-01 | Correctness | 0 double charges and 0 negative balances in the duplicate-request and concurrent-payment tests | Automated tests for hard cases 1 and 4; count the results | Must |
| NFR-02 | Money precision | 100% of money values use exact decimal types; 0 floating-point money values; rounding to 2 decimals (piasters) | Code review check and unit tests on fee rounding | Must |
| NFR-03 | Performance | 100 payments per second sustained for 1 minute against the mock billers, with 95% of API responses under 2 seconds | Load test run against docker compose; report the numbers | Should |
| NFR-04 | Resilience | When one mock biller is down, 100% of payments to the other billers still complete | Integration test with one failing biller | Must |
| NFR-05 | Modifiability | Adding a biller or applying the ElectroCo v2 change touches only the Biller Integration module and configuration (0 other modules changed) | List of changed files in the change-request report | Must |
| NFR-06 | Auditability | 100% of money movements and admin actions have an audit record with who, when and why | Test comparing the number of ledger entries and admin actions with audit records | Must |
| NFR-07 | Testability | At least 70% line coverage on domain logic, and one automated test for each of the 8 hard cases | Coverage report produced by the CI pipeline | Must |
| NFR-08 | Security | 100% of endpoints except registration and login reject requests without valid authentication; passwords stored only as salted hashes; customers cannot read other customers' data | API tests for access control and a check of stored password values | Must |

---

## 5. Requirements Prioritization

| Priority | Meaning | Stories |
|---|---|---|
| Must | Essential, the system fails without it | US-01, 02, 03, 04, 06, 07, 08, 09, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 22, 24, 26, 29 |
| Should | Important but not essential for the first working version | US-05, 20, 21, 23, 25, 27, 31 |
| Could | Optional enhancement | US-28, US-30 |

---

## 6. Ambiguities and Decisions

These are the questions we found while reading the brief, with the decision we took. Items marked "confirm" should be checked with the TA.

**A-01 — Which payments count towards the daily limit?**  
Decision: Payments in FundsHeld, SentToBiller, Unknown or Completed count. Rejected, Failed and Refunded payments do not. *(Decided)*

**A-02 — Does the limit apply to the bill amount or to amount plus fee?**  
Decision: To the total charged to the wallet (amount plus fee). *(Confirm)*

**A-03 — Does the 5 to 10,000 EGP rule apply to the bill amount or to the total?**  
Decision: To the bill amount. *(Confirm)*

**A-04 — In which time zone does "day" start for the daily limit?**  
Decision: Africa/Cairo, from midnight. *(Decided)*

**A-05 — Does the velocity rule (more than 5 in 60 seconds) count rejected attempts?**  
Decision: Yes, all new payment attempts count. A repeated request with the same idempotency key counts once. *(Decided)*

**A-06 — Is the service fee returned when a payment fails?**  
Decision: Yes. The whole held total (amount plus fee) is released. *(Decided)*

**A-07 — Is agent commission reversed if a completed payment is later refunded (FR-27)?**  
Decision: Yes, the 40% commission is taken back from the agent's wallet. *(Confirm)*

**A-08 — From whose wallet does an agent payment come?**  
Decision: From the customer's wallet, only after the customer gives a confirmation code to the agent. The commission goes to the agent's wallet. Alternative (agent wallet funded by customer cash) is not used. *(Confirm)*

**A-09 — How is the mobile fee rounded (1.5%, minimum 1 EGP)?**  
Decision: Round half up to 2 decimals after applying the minimum. *(Decided)*

**A-10 — Who chooses the promotion biller and dates?**  
Decision: An admin, through configuration. One biller at a time, with start and end dates. *(Decided)*

**A-11 — What if TopUpNet never calls back?**  
Decision: The payment stays Unknown and held, and is resolved by the settlement file. It is never refunded automatically. *(Decided)*

**A-12 — Is NetCo (batch CSV) required?**  
Decision: No. It is optional and out of scope unless time allows. *(Decided)*

**A-13 — How do users log in, and which roles exist?**  
Decision: Phone or email plus password. Roles: customer, agent, support, admin, auditor. *(Decided)*

**A-14 — When a customer requests a refund of a Completed payment, who pays back?**  
Decision: PayLink returns the money to the wallet after support approval. Recovering it from the biller is outside our scope. *(Confirm)*

**A-15 — Which notification channels?**  
Decision: SMS and push on completion and failure. Email is optional. Channels are configurable. *(Decided)*

**A-16 — The brief says Completed is final, but FR-27 allows a refund of a Completed payment, and the state diagram has no Completed to Refunded transition.**  
Decision: The payment stays Completed. A refund is a separate Refund record (Requested, Approved, Processed, Rejected) that creates compensating ledger entries. The state diagram of section 2.5 is unchanged. *(Confirm)*

**A-17 — A Basic account has a 5,000 EGP daily limit but a single payment may be up to 10,000 EGP.**  
Decision: Both rules apply. A Basic account cannot pay above its daily limit, so payments above 5,000 EGP need a Verified account. *(Decided)*

**A-18 — Does a duplicate request with the same key but a different amount count as a new payment?**  
Decision: No. It is rejected as a conflict (US-11) and does not create a payment. *(Decided)*

---

## 7. Business Rules (configuration values)

All values below are configuration, never hard-coded.

| Rule | Value |
|---|---|
| Daily limit | 5,000 EGP Basic, 30,000 EGP Verified |
| Single payment | min 5 EGP, max 10,000 EGP (bill amount) |
| Fee: electricity, water | Fixed 2.50 EGP |
| Fee: mobile top-up | 1.5% of amount, minimum 1 EGP |
| Fee: internet | 2 EGP up to 200 EGP, 4 EGP above |
| Promotion | Fee 0 for one chosen biller between a start and an end date |
| Agent commission | 40% of the service fee, credited when the payment completes |
| Velocity | More than 5 payments in 60 s blocks the account for 10 minutes |
| Biller timeout | 10 s for live billers, then Unknown |
| Unknown re-query | 3 times, after 1, 5 and 15 minutes, then wait for reconciliation |
| Notification retry | 3 retries, then undelivered |
| Money type | Exact decimals, 2 decimal places, never floating point |

---

## 8. Assumptions

- Every customer has exactly one EGP wallet, created at registration.
- Billers are mock servers that follow the instructors' contract and can be told to fail on purpose.
- The service fee is added on top of the bill amount.
- PayLink keeps its own records of every payment and ledger entry; balances are always computed from the ledger.
- Biller responses can be late, duplicated or missing.
