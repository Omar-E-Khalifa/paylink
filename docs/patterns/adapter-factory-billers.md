# Adapter + Factory: one interface for every biller

**Where:** `integration/service` — `BillerAdapter`, `ElectroCoAdapter`, `AquaCoAdapter`, `TopUpNetAdapter`, `NetCoAdapter`, `BillerAdapterRegistry`
**Author:** Youssef Ibrahim (Member 2)
**Requirements:** brief 2.4 and 2.6, US-18, NFR-04, HC-08, ElectroCo v2 change request

## 1. Problem

PayLink pays bills at billers that have nothing in common:

| Biller | Protocol | Amounts | How the result arrives |
|---|---|---|---|
| ElectroCo | REST/JSON (v2: renamed fields, signed requests) | pounds (v2: piasters) | in the answer, under 1 s |
| AquaCo | SOAP-style XML, one endpoint | pounds, `ResultCode` numbers | in the answer, 2–4 s |
| TopUpNet | REST/JSON | pounds | later, by callback |
| NetCo | daily batch file | — | next morning |

Payment Processing must not know any of this. If it did, every new biller, and every change at an existing one, would touch the payment service. The brief tests exactly that twice: HC-08 (add a biller) and the ElectroCo v2 change request (change a biller). In both cases, nothing outside `integration` may change.

There is also a money rule that every biller has to follow the same way. **Unreachable** means the request never left PayLink, so it is safe to fail and release the hold. **No answer** means the biller may have taken the money, so the payment becomes Unknown and is never refunded on a guess (brief 2.5).

## 2. Code before (without the pattern)

This is the shape the pattern replaces, sketched for comparison; it was never merged.

```java
// PaymentService knows every biller's wire format
BillerResult result;
switch (billerCode) {
    case "ELECTROCO" -> {
        String json = "{\"reference\":\"" + ref + "\",\"meterNumber\":\"" + fields.get("meterNumber")
                + "\",\"amount\":\"" + amount + "\"}";
        HttpResponse<String> r = http.send(post(electroUrl + "/api/v1/payments", json), ofString());
        result = r.statusCode() == 200 ? success(...) : failed(...);   // a timeout throws here
    }
    case "AQUACO" -> {
        String xml = "<PayBill><TxnRef>" + ref + "</TxnRef>...";       // XML built by hand
        ...                                                            // ResultCode 205 -> ?
    }
    case "TOPUPNET" -> ...                                             // async: where does the answer go?
    default -> throw new IllegalArgumentException(billerCode);
}
```

The problems:
- Every biller change edits `PaymentService`.
- Timeout, unreachable and 5xx are handled differently in every branch.
- A fourth biller means another `case`.

## 3. AI prompt and answer

**Tool:** Claude Opus 5.5 (claude.ai), during Sprint 1 and Phase 2. The prompts were written in Egyptian Arabic; the English below is a faithful translation.

> **Prompt (summary of the session):** "I'm Member 2. Build the three biller adapters behind `BillerAdapter` and `BillerAdapterRegistry` against our mock billers. Packaging must follow ADR-0001 (`<module>/{controller,dto,entity,service,repository,exception}`). If anything conflicts with the assignment or the agreed items, don't do it and tell me."

> **Answer (summary):** The AI wrote three items:
> - One adapter per biller, each translating only.
> - A shared `BillerHttp` helper that sorts every call into ANSWERED, UNREACHABLE or NO_ANSWER.
> - A registry built from every `BillerAdapter` bean, refusing two adapters for the same code.
>
> Each adapter keeps its wire format in one `*Messages` class. It also wrote 34 adapter tests against a JDK `HttpServer` stub, and checked all three adapters against the real mocks: 20 of 20 checks passed.

## 4. Critique (what review changed)

1. **One money rule, not one per adapter.** Review checked every HTTP status against the money rule and asked for it to live in one place, `BillerResults.forUnexpectedStatus`:
   - 503 is a clear "down", so the payment fails and is released.
   - Any other 5xx is ambiguous, so the payment becomes Unknown.
   - A 404 on the re-query is "not received yet", so the result is PENDING, not FAILED.
2. **Controller in the wrong package.** The TopUpNet callback controller was first placed in `integration/service`. ADR-0001 says controllers live in `controller`, so it was moved to `integration/controller`.
3. **The callback endpoint has no user token.** That made it a way to move money. Payment Processing now acts only on what the biller's status query confirms (see [state-payment.md](state-payment.md)).
4. **XML safety.** Review checked the AquaCo parser: it disables DOCTYPE declarations (`disallow-doctype-decl`), so a malicious answer cannot use XXE.
5. **Test hygiene.** The stub biller's idle threads kept the test JVM alive for 60 s. They are now stopped with `shutdownNow()`, and the tests run in under 2 s.
6. **Factory, not switch.** A `switch` over the biller code would make HC-08 a change to the factory. The registry instead collects beans, so the factory never changes.

## 5. Final code

```java
public interface BillerAdapter {               // Adapter: one target interface
    BillerCode code();
    InquiryResult inquire(InquiryRequest request);
    BillerResult pay(BillerPaymentRequest request);
    BillerResult queryStatus(String paymentReference);
}

@Component
public class BillerAdapterRegistry {           // Factory: code -> adapter, built from beans
    private final Map<BillerCode, BillerAdapter> adapters = new EnumMap<>(BillerCode.class);

    public BillerAdapterRegistry(List<BillerAdapter> all) {
        for (BillerAdapter adapter : all) {
            BillerAdapter previous = adapters.putIfAbsent(adapter.code(), adapter);
            if (previous != null) {
                throw new IllegalStateException("Two adapters for biller " + adapter.code());
            }
        }
    }

    public BillerAdapter get(BillerCode code) { ... throws UnsupportedBillerException }
}
```

The ElectroCo adapter's `pay`, with the shared money rule:

```java
Reply reply = BillerHttp.send(http, signed(builder, "POST", path, body) ... );
if (reply.outcome() == UNREACHABLE) return BillerResult.failed(BILLER_UNAVAILABLE, "UNREACHABLE");
if (reply.outcome() == NO_ANSWER)   return BillerResult.timeout();          // -> Unknown, money held
if (reply.status() == 200 || reply.status() == 422) return result(parse(reply.body()));
return BillerResults.forUnexpectedStatus(reply.status());                    // 503 fail, other 5xx Unknown
```

Payment Processing sees only this:

```java
BillerAdapter adapter = billers.get(BillerCode.valueOf(service.billerCode()));
BillerOutcome outcome = callBiller(adapter, new BillerPaymentRequest(reference, adapter.code(), fields, amount));
```

## 6. Proof that it holds

| Change | Files changed (`git diff --stat`) | Outside `integration`? |
|---|---|---|
| **HC-08: NetCo, a fourth biller** | `NetCoAdapter.java`, `NetCoAdapterTest.java`, 2 lines in `application.properties` | No |
| **ElectroCo API v2** (renamed fields, piasters, HMAC signature) | `ElectroCoAdapter`, `ElectroCoMessages`, new `ElectroCoSignature`, `BillerProperties`, `IntegrationConfig`, their tests, 2 lines in `application.properties` | No. The catalog still says `meterNumber` and PayLink still works in pounds. |

`ModuleBoundaryTest` stays green on both PRs.
