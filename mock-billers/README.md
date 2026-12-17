# Mock billers

Three small servers that play ElectroCo, AquaCo and TopUpNet (brief section 2.4), so PayLink can be
tested and demoed without real billers. Each one can be told to fail on purpose. NetCo (daily CSV
batch) is optional in FR-15 and not mocked.

Plain Java 17, no libraries. `docker compose up --build` starts them with the rest of the stack.

| Mock | Port | Style | Normal speed |
|---|---|---|---|
| ElectroCo v1 + v2 | 9001 | REST/JSON; v1 in EGP pounds, v2 in piasters and signed | 50-300 ms |
| AquaCo | 9002 | SOAP-style XML, one endpoint | 2-4 s |
| TopUpNet | 9003 | REST/JSON, answers `ACCEPTED`, result comes by callback | callback after 5 s (`CALLBACK_DELAY_MS`) |

Inside docker compose PayLink reaches them at `http://electroco-mock:9001`, `http://aquaco-mock:9002`
and `http://topupnet-mock:9003` (also passed to the app as `BILLERS_*_URL`).

Field names and error codes below are ours. If the instructors publish exact ones, change them here
and in the matching adapter's mapping class only.

## ElectroCo (9001)

| Call | Request | Answer |
|---|---|---|
| Inquiry | `GET /api/v1/bills/{meterNumber}` | 200 `{"meterNumber","amountDue":"350.00","currency":"EGP"}`, or 404 `EC_INVALID_METER` |
| Pay | `POST /api/v1/payments` `{"reference","meterNumber","amount":"350.00"}` | 200 `{"status":"PAID","receiptNumber",...}`, or 422 `{"status":"FAILED","errorCode",...}` |
| Status | `GET /api/v1/payments/{reference}` | 200 with `status` PAID/FAILED, or 404 `EC_PAYMENT_NOT_FOUND` (never received) |

Seed meters: `123456` = 350.00, `111111` = 89.90, `999999` = 1200.00.
Error codes: `EC_INVALID_METER`, `EC_BILL_ALREADY_PAID`, `EC_PAYMENT_REFUSED`, `EC_SYSTEM_ERROR`.

### ElectroCo API v2 (Phase 2 change request)

ElectroCo announces v2 (brief 2.4): field names change, amounts move to piasters, and every request
is signed. v1 keeps working beside it on the same bills and payments.

| Call | Request | Answer |
|---|---|---|
| Inquiry | `GET /api/v2/bills/{meterId}` | 200 `{"meterId","dueAmountPiasters":35000,"currency":"EGP"}`, or 404 `EC_INVALID_METER` |
| Pay | `POST /api/v2/payments` `{"clientReference","meterId","amountPiasters":35000}` | 200 `{"paymentStatus":"PAID","receiptId","paidAmountPiasters"}`, or 422 `{"paymentStatus":"FAILED","reasonCode","message"}` |
| Status | `GET /api/v2/payments/{clientReference}` | 200 with `paymentStatus` PAID/FAILED, or 404 `EC_PAYMENT_NOT_FOUND` |

Renamed fields: `meterNumber` -> `meterId`, `reference` -> `clientReference`, `amountDue` ->
`dueAmountPiasters`, `amount` -> `amountPiasters`, `status` -> `paymentStatus`, `receiptNumber` ->
`receiptId`, `errorCode` -> `reasonCode`. Amounts are JSON integers in piasters (350.00 EGP = 35000).

Signing: every v2 request sends `X-EC-Timestamp` (epoch seconds) and `X-EC-Signature`, the lower-case
hex HMAC-SHA256 of `METHOD + "\n" + path + "\n" + timestamp + "\n" + body` (decoded path without the
query; empty body for GET), keyed with the shared secret `ELECTROCO_V2_SECRET` (default
`electroco-v2-dev-secret`). Missing or wrong signature: 401 `EC_BAD_SIGNATURE`. Timestamp more than
5 minutes off: 401 `EC_STALE_REQUEST`.

## AquaCo (9002)

`POST /AquaService` with XML. The operation is the first element in `soap:Body` (an envelope is optional).
HTTP is always 200; the outcome is `ResultCode` (0 = success).

```xml
<soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"><soap:Body>
  <PayBill><TxnRef>PL-1</TxnRef><AccountNo>5001</AccountNo><Amt>210.00</Amt></PayBill>
</soap:Body></soap:Envelope>
```

Operations: `BillInquiry(AccountNo)` -> `DueAmt`; `PayBill(TxnRef, AccountNo, Amt)` -> `AquaRef`;
`TxnStatus(TxnRef)` -> `TxnState` PAID/FAILED, or ResultCode 404 if never received.
Seed accounts: `5001` = 210.00, `5002` = 75.25, `5003` = 990.00.
Result codes: `101` invalid account, `205` amount exceeds bill (always enforced), `301` already paid, `500` system error.

## TopUpNet (9003)

| Call | Request | Answer |
|---|---|---|
| Check number | `GET /v2/subscribers/{msisdn}` | 200 `ACTIVE`, or 404 `INVALID_MSISDN` |
| Top up | `POST /v2/topups` `{"clientRef","msisdn","value":"50.00","callbackUrl"}` | 202 `{"txnId","status":"ACCEPTED"}`; 422 for an invalid number |
| Status | `GET /v2/topups/{clientRef}` | `status` PENDING, SUCCESS or FAILED; 404 if never received |

Callback, POSTed to `callbackUrl`: `{"clientRef","txnId","status":"SUCCESS"|"FAILED","errorCode","value"}`.
Retried up to 3 times if PayLink is unreachable or answers 5xx. Valid numbers: `01[0125]` + 8 digits.
Error codes: `INVALID_MSISDN`, `OPERATOR_REJECTED`, `SYSTEM_ERROR`.

All three mocks treat a repeated reference (`reference` / `TxnRef` / `clientRef`) as the same payment:
they return the first result and never pay twice.

## Making them fail (all mocks)

| Call | What it does |
|---|---|
| `POST /admin/mode` | Change behaviour, e.g. `{"delayMs":12000}`, `{"failWith":"205"}`, `{"down":true}`, `{"duplicateCallback":true}` (TopUpNet), `{"callbackDelayMs":1000}` (TopUpNet). `null` clears a value. Unknown keys or codes give 400. |
| `GET /admin/mode` | Current mode and the allowed `failWith` codes |
| `POST /admin/reset` | Normal mode, seed bills, forget all payments (call before each test) |
| `POST /admin/bills` | Set a bill: ElectroCo `{"meterNumber","amountDue"}`, AquaCo `{"accountNo","dueAmt"}` |
| `GET /admin/settlement` | Settlement file (CSV) of every payment received |
| `POST /admin/settlement` | Add a line PayLink may not have: `{"reference","account","amount"}` |
| `GET /admin/stats` | `payRequests` (duplicates included) and `settled` |

Delay and `down` affect only the biller endpoints, never `/admin`. A delayed payment is still
processed after the delay even if PayLink has stopped waiting, as a real biller would.

## Hard cases (brief 2.7)

| # | Set up |
|---|---|
| 1 Same payment twice | Send it twice; `GET /admin/stats` must show one settled payment |
| 2 ElectroCo takes 12 s | ElectroCo `{"delayMs":12000}`; PayLink times out at 10 s -> Unknown; the re-query then finds it PAID |
| 3 AquaCo refuses | AquaCo `{"failWith":"205"}`, or pay more than the bill |
| 6 Callback twice | TopUpNet `{"duplicateCallback":true}` |
| 7 Settlement has a Failed payment | `POST /admin/settlement` with that payment's reference |
| Resilience (NFR) | One mock `{"down":true}`; payments to the other two must still work |
