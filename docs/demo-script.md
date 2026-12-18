# PayLink 8-minute demo script

**Goal:** show the complete stack started with the README's two commands, a successful
ElectroCo API v2 payment, duplicate-request idempotency (HC-01), a refused AquaCo payment
refunded (HC-03), a slow ElectroCo payment left Unknown and then resolved by the re-query
job (HC-02), settlement reconciliation over the admin API and RabbitMQ consumer, and the
pipeline deploying with a documented rollback.

**Length:** 8:00 (target 7:45; times are cumulative).
**Prerequisites:** Docker Desktop running, repository cloned on the `final` tag, ports 8080,
15672 and 9001-9003 free. Two terminals (T1 shell, T2 shell) and a browser.
All shell commands below are bash; the appendix has PowerShell equivalents.

> The commands use the real API, the mock biller `/admin/*` controls, and the admin
> reconciliation API. The only local database command is the one-time ADMIN bootstrap:
> the system has no public admin sign-up and no seeded admin account.

## 0:00–0:40 — Start the system with two commands

T1 (the second command stays in the foreground; use T2 for the API calls):

```bash
git clone https://github.com/Omar-E-Khalifa/paylink.git && cd paylink
docker compose up --build
```

T2 after the stack is healthy:

```bash
curl -fsS http://localhost:8080/actuator/health
docker compose ps
```

**Show:** `{"status":"UP"}` and six healthy containers: `app`, `db`, `rabbitmq`,
`electroco-mock`, `aquaco-mock`, `topupnet-mock`. Open http://localhost:15672
(`paylink` / `paylink_dev`) and point at the `paylink.payment.events` exchange, the
`paylink.notifications.payment-events` queue and the reconciliation-owned
`paylink.reconciliation.payment-events` queue (both bound to the same exchange with their
own DLQs). Say that the default Compose profile is `rabbit`; setting
`SPRING_PROFILES_ACTIVE=default` keeps the same stack on the in-process publisher.

## 0:40–1:35 — Register, top up, inspect the catalog

```bash
BASE=http://localhost:8080
curl -s -X POST $BASE/api/auth/register -H 'Content-Type: application/json' \
  -d '{"fullName":"Sara Demo","email":"sara.demo@example.com","phone":"+201001112223","password":"password123"}'
TOKEN=$(curl -s -X POST $BASE/api/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"sara.demo@example.com","password":"password123"}' \
  | sed -E 's/.*"accessToken":"([^"]+)".*/\1/')
curl -s $BASE/api/catalog/services -H "Authorization: Bearer $TOKEN"
curl -s -X POST $BASE/api/wallets/me/top-ups -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"reference":"demo-topup-1","amount":1000.00}'
curl -s $BASE/api/wallets/me/balance -H "Authorization: Bearer $TOKEN"
```

**Show:** the registered customer is `BASIC`; the catalog lists ElectroCo `ELECTRICITY`
service id `11000000-0000-0000-0000-000000000001` with required field `meterNumber`,
AquaCo `WATER` id `...0002` with `accountNumber`, and TopUpNet `MOBILE` id `...0003` with
`phoneNumber`; the wallet now has `available` 1000.00 and `held` 0.00. (If re-running on a
non-fresh database, use a new email address.)

## 1:35–2:50 — Successful ElectroCo API v2 payment

The mock's biller endpoints speak v2 (`/api/v2`, renamed fields, piasters, signed
requests). Resetting restores the normal delay (50–300 ms) and seed bills; set a bill and
inquire, then pay 350.00 EGP.

```bash
curl -s -X POST http://localhost:9001/admin/reset
curl -s -X POST http://localhost:9001/admin/bills -H 'Content-Type: application/json' \
  -d '{"meterNumber":"12345678","amountDue":"350.00"}'
curl -s -X POST $BASE/api/payments/inquiry -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"serviceId":"11000000-0000-0000-0000-000000000001","fields":{"meterNumber":"12345678"}}'
curl -s -X POST $BASE/api/payments -H "Authorization: Bearer $TOKEN" \
  -H 'Idempotency-Key: demo-pay-1' -H 'Content-Type: application/json' \
  -d '{"serviceId":"11000000-0000-0000-0000-000000000001","fields":{"meterNumber":"12345678"},"amount":350.00}'
curl -s $BASE/api/wallets/me/balance -H "Authorization: Bearer $TOKEN"
docker compose logs --tail=15 electroco-mock
```

**Show:** inquiry `billAmount` 350.00, `fee` 2.50, `totalAmount` 352.50; payment is
`COMPLETED` with an ElectroCo receipt in `billerReference` (`EC-R-...`); balance is 647.50
available / 0.00 held. The mock log shows `POST /api/v2/payments -> 200` and
`GET /api/v2/bills/12345678 -> 200`; PayLink's catalog and API still use `meterNumber` and
EGP — `ElectroCoAdapter` translates to `meterId`/`clientReference`/`amountPiasters` and
signs every request with `X-EC-Timestamp` and `X-EC-Signature` (the 14 tests in
`ElectroCoAdapterTest` assert the signature and exact piasters).

## 2:50–3:30 — Duplicate request (HC-01)

Send the exact same payment request again with the same `Idempotency-Key: demo-pay-1`.

```bash
curl -s -X POST $BASE/api/payments -H "Authorization: Bearer $TOKEN" \
  -H 'Idempotency-Key: demo-pay-1' -H 'Content-Type: application/json' \
  -d '{"serviceId":"11000000-0000-0000-0000-000000000001","fields":{"meterNumber":"12345678"},"amount":350.00}'
curl -s http://localhost:9001/admin/stats
```

**Show:** the second answer has the same `id`, `reference` and `status`; the mock reports
one pay request and one settled payment; the wallet is still 647.50 available / 0.00 held
(one `HOLD` and one `CAPTURE` only).

## 3:30–4:40 — Failed payment and refund (HC-03)

AquaCo seed account `5001` is due 210.00 EGP. Paying 250.00 makes AquaCo refuse with result
code `205` (amount exceeds bill).

```bash
curl -s -X POST $BASE/api/payments -H "Authorization: Bearer $TOKEN" \
  -H 'Idempotency-Key: demo-pay-2' -H 'Content-Type: application/json' \
  -d '{"serviceId":"11000000-0000-0000-0000-000000000002","fields":{"accountNumber":"5001"},"amount":250.00}' \
  | tee /tmp/aquaco-failed.json
FAILED_REF=$(sed -E 's/.*"reference":"([^"]+)".*/\1/' /tmp/aquaco-failed.json)
curl -s $BASE/api/wallets/me/balance -H "Authorization: Bearer $TOKEN"
```

**Show:** final status `REFUNDED` (transition history is `FAILED` then `REFUNDED`),
`failureCode` `AMOUNT_EXCEEDS_BILL`, customer-facing message that the amount is higher
than the bill, and wallet available back to 647.50 / held 0.00. The failure event goes
through RabbitMQ to Notifications (one failure SMS/email/push record, no hold left). The
saved `$FAILED_REF` is used in reconciliation below.

## 4:40–5:05 — Slow ElectroCo becomes Unknown (HC-02 setup)

Set a 50.00 bill and delay ElectroCo's biller endpoints by 12 s. The adapter timeout is
10 s, so the payment becomes `UNKNOWN` and the money stays held; it is never refunded on a
guess. Keep the slow payment reference for the re-query check after reconciliation.

```bash
curl -s -X POST http://localhost:9001/admin/bills -H 'Content-Type: application/json' \
  -d '{"meterNumber":"22222222","amountDue":"50.00"}'
curl -s -X POST http://localhost:9001/admin/mode -H 'Content-Type: application/json' \
  -d '{"delayMs":12000}'
curl -s -X POST $BASE/api/payments -H "Authorization: Bearer $TOKEN" \
  -H 'Idempotency-Key: demo-pay-3' -H 'Content-Type: application/json' \
  -d '{"serviceId":"11000000-0000-0000-0000-000000000001","fields":{"meterNumber":"22222222"},"amount":50.00}' \
  | tee /tmp/electroco-slow.json
SLOW_REF=$(sed -E 's/.*"reference":"([^"]+)".*/\1/' /tmp/electroco-slow.json)
curl -s $BASE/api/wallets/me/balance -H "Authorization: Bearer $TOKEN"
```

**Show:** after about 10 s the answer is `UNKNOWN`, with the message that the payment is
being processed and the money stays reserved; balance is 595.00 available / 52.50 held
(50.00 bill + 2.50 fee), with no refund. The mock finishes the delayed payment after
12 s, so a later status query will find it paid. PayLink's re-query job runs every 15 s
and asks again 1, 5 and 15 minutes after `UNKNOWN`.

## 5:05–6:05 — Reconciliation and the RabbitMQ event journal (HC-07)

While the 1-minute re-query delay passes, create the local demo admin. There is no public
admin sign-up, so the README/local demo uses one documented SQL insert (BCrypt hash of
`password123` for `admin.demo@example.com`):

```bash
docker compose exec -T db psql -U paylink -d paylink <<'SQL'
INSERT INTO users (id, user_type, full_name, email, password_hash)
VALUES ('00000000-0000-0000-0000-0000000000ad', 'ADMIN', 'Demo Admin',
        'admin.demo@example.com', '$2a$10$sAOFmAftoKzQhBpwjLiF6eD3IArWoNC9uTtJvnNyWe4eKZfbRJwpq');
SQL
ADMIN_TOKEN=$(curl -s -X POST $BASE/api/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"admin.demo@example.com","password":"password123"}' \
  | sed -E 's/.*"accessToken":"([^"]+)".*/\1/')
curl -s -X POST "$BASE/api/admin/reconciliation/runs?billerCode=ELECTROCO" \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: text/csv' \
  --data-binary "reference,biller_reference,account,amount,paid_at
$FAILED_REF,AQ-REF-1,5001,250.00,2026-12-18T00:00:00Z"
curl -s "$BASE/api/admin/reconciliation/events?billerCode=ELECTROCO" \
  -H "Authorization: Bearer $ADMIN_TOKEN"
```

**Show:** the `201` report has `status` `COMPLETED`, `settlementRecords` 1,
`discrepancies` 1 and `diffs[0].type` `SETTLED_BUT_FAILED` with
`paymentReference` `$FAILED_REF` and `paymentStatus` `REFUNDED`; the payment is not
changed automatically and money does not move. Retrieve the stored run with
`GET /api/admin/reconciliation/runs/{id}` (the `id` is in the report). The events endpoint
lists the payment outcomes the reconciliation module consumed from its own RabbitMQ queue
`paylink.reconciliation.payment-events`; its idempotent journal prevents duplicates on
redelivery.

## 6:05–6:35 — Unknown payment resolved by re-query (HC-02 result)

Poll the slow payment once the 1-minute re-query has run (wait up to 15 s for the job's
15-second poll if necessary):

```bash
curl -s $BASE/api/payments/$SLOW_REF -H "Authorization: Bearer $TOKEN"
curl -s $BASE/api/wallets/me/balance -H "Authorization: Bearer $TOKEN"
```

**Show:** `status` is now `COMPLETED` with ElectroCo's receipt in `billerReference`; the
held 52.50 was captured and balance is 595.00 available / 0.00 held (no second charge, no
refund). Say that if the re-query still found nothing, the payment would stay `UNKNOWN`
and wait for the next re-query/reconciliation rather than guessing.

## 6:35–7:35 — Pipeline deploying and rollback

Switch to the repository's GitHub Actions tab and show the latest workflow run on `main`:
`build` (compile), `lint` (Checkstyle), `test` (291 tests in 48 suites, JaCoCo line
coverage 87.9% against the 70% gate, coverage artifact), `docker` (six-container Compose
stack), and the `deploy` job that runs only on a `main` push: it starts the stack with
`docker compose up -d --build --wait --wait-timeout 180`, verifies
`GET /actuator/health` contains `{"status":"UP"}`, and always runs `docker compose down
-v`. Show `docs/deployment/rollback.md`: either revert the bad merge on `main` and push
so the deploy job redeploys, or check out the previous known-good tag/commit, run
`docker compose up -d --build --wait --wait-timeout 180`, and verify
`/actuator/health`. Flyway migrations are forward-only, so a rollback that crosses a
migration restores the pre-deploy volume or adds a new corrective migration.

## 7:35–8:00 — Wrap-up

Show the repository deliverables: `docs/final-report.md` and `docs/final-report.pdf`
(architecture, pattern catalogue, tests/coverage, pipeline, ElectroCo v2, AI lessons),
`docs/patterns/` (Strategy, Chain of Responsibility, Adapter + Factory, State, Observer,
plus Command), `docs/adr/` (ADR-0001 to ADR-0004), `docs/tests/hard-cases.md`,
`docs/deployment/load-test-results.md` (6000/6000, p95 471 ms) and
`docs/prompt-log.md`. Finish on the tag: `git checkout final` and
`git tag --points-at HEAD` shows `final`.

---

## Appendix: PowerShell equivalents

```powershell
$BASE = 'http://localhost:8080'

# Register, login, top up, catalog (register only once on a fresh database)
Invoke-RestMethod -Method Post "$BASE/api/auth/register" -ContentType 'application/json' -Body '{"fullName":"Sara Demo","email":"sara.demo@example.com","phone":"+201001112223","password":"password123"}'
$TOKEN = (Invoke-RestMethod -Method Post "$BASE/api/auth/login" -ContentType 'application/json' -Body '{"email":"sara.demo@example.com","password":"password123"}').accessToken
$H = @{ Authorization = "Bearer $TOKEN" }
Invoke-RestMethod "$BASE/api/catalog/services" -Headers $H
Invoke-RestMethod -Method Post "$BASE/api/wallets/me/top-ups" -Headers $H -ContentType 'application/json' -Body '{"reference":"demo-topup-1","amount":1000.00}'

# Mock controls (ElectroCo 9001, AquaCo 9002, TopUpNet 9003)
Invoke-RestMethod -Method Post 'http://localhost:9001/admin/reset'
Invoke-RestMethod -Method Post 'http://localhost:9001/admin/mode' -ContentType 'application/json' -Body '{"delayMs":0}'

# One-time local ADMIN bootstrap (no seeded admin exists)
$sql = @'
INSERT INTO users (id, user_type, full_name, email, password_hash)
VALUES ('00000000-0000-0000-0000-0000000000ad', 'ADMIN', 'Demo Admin', 'admin.demo@example.com', '$2a$10$sAOFmAftoKzQhBpwjLiF6eD3IArWoNC9uTtJvnNyWe4eKZfbRJwpq');
'@
$sql | docker compose exec -T db psql -U paylink -d paylink
$ADMIN_TOKEN = (Invoke-RestMethod -Method Post "$BASE/api/auth/login" -ContentType 'application/json' -Body '{"email":"admin.demo@example.com","password":"password123"}').accessToken

# Reconciliation CSV
$csv = "reference,biller_reference,account,amount,paid_at`n$FAILED_REF,AQ-REF-1,5001,250.00,2026-12-18T00:00:00Z"
Invoke-RestMethod -Method Post "$BASE/api/admin/reconciliation/runs?billerCode=ELECTROCO" -Headers @{ Authorization = "Bearer $ADMIN_TOKEN" } -ContentType 'text/csv' -Body $csv
```

**Contingency:** if Docker is unavailable on the recording machine, run the same HTTP flow
against the embedded PostgreSQL test harness (`.\mvnw verify`) and show the
`HardCasesTest` / `ReconciliationApiTest` / `ElectroCoAdapterTest` results; state clearly
that the video was recorded with the test harness and show the passing CI `docker` and
`deploy` jobs.
