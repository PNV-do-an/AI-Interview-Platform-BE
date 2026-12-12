# AI Credit Metering – Request Flows

- Feature: AI Credit Metering
- Branch context: `feature/ai-credit-metering` / `dev`
- Date: 2026-12-08
- Purpose: describe the request lifecycle, credit units, ledger transitions, pricing, replay, migration, and failure paths.

## 1. Main idea

The system separates three concepts:

1. `ai_credit_balance.balance_micro`: the current spendable balance.
2. `ai_credit_period`: monthly grant usage, paid usage, held amounts, and expired grant amounts.
3. `ai_credit_tx`: the immutable-style ledger of grants, reservations, usage settlement, refund, expiry, shortfall, purchase, and replay payload.

One credit equals `1,000,000` micro-credit.

The common AI path is coordinated by [`AiExecutionTemplate`](../../../src/main/java/com/aiinterview/platform/service/ai/credit/AiExecutionTemplate.java). It keeps the database transaction short: reserve and settlement use transactions, while the provider call runs outside a database transaction.

## 2. Request entry points

### User credit APIs

Implemented in [`AiCreditController`](../../../src/main/java/com/aiinterview/platform/controller/payment/AiCreditController.java):

| Endpoint | Purpose | Credit effect |
|---|---|---|
| `GET /api/v1/ai-credits/balance` | Read balance and today usage | Runs legacy migration first; read-only afterwards |
| `GET /api/v1/ai-credits/packages` | List active packages | No credit effect |
| `POST /api/v1/ai-credits/purchase/{packageId}` | Buy a package | Debits wallet and adds purchased credit atomically |
| `POST /api/v1/ai-credits/use` | Old credit API | Always returns `400 USE_CREDIT_DEPRECATED` |

### AI request APIs

The free interview endpoints are implemented in [`FreeInterviewAssistantController`](../../../src/main/java/com/aiinterview/platform/controller/ai/FreeInterviewAssistantController.java):

| Endpoint | Feature code | Result |
|---|---|---|
| `POST /api/v1/ai-interview/question` | `AI_INTERVIEW_QUESTION` | JSON interview question |
| `POST /api/v1/ai-interview/transcribe` | `AI_INTERVIEW_TRANSCRIBE` | Audio transcription |
| `POST /api/v1/ai-interview/evaluate` | `AI_INTERVIEW_EVALUATE` | Rubric evaluation JSON |

Other metered call sites:

- CV upload and text parse in [`CvServiceImpl`](../../../src/main/java/com/aiinterview/platform/service/document/impl/CvServiceImpl.java).
- Study question generation/evaluation in [`AIQuestionServiceImpl`](../../../src/main/java/com/aiinterview/platform/service/interview/impl/AIQuestionServiceImpl.java).
- JD skill extraction in [`AdminPositionServiceImpl`](../../../src/main/java/com/aiinterview/platform/service/admin/impl/AdminPositionServiceImpl.java).

Admin price management is implemented in [`AdminAiPricingController`](../../../src/main/java/com/aiinterview/platform/controller/admin/AdminAiPricingController.java):

`GET/POST /api/v1/admin/ai-pricing`, `PUT /api/v1/admin/ai-pricing/{id}`, and `DELETE /api/v1/admin/ai-pricing/{id}`.

## 3. Common AI request flow

```text
HTTP request
   |
   v
Controller authentication + request parsing
   |
   v
Feature service builds input and reads request/idempotency headers
   |
   v
AiExecutionTemplate
   |-- validate idempotency key
   |-- load feature config
   |-- reject disabled/OFF feature
   |-- replay completed request if possible
   |-- rate limit
   |-- resolve price and snapshot it
   |-- build provider request from server config
   |-- validate input size
   |-- reserve credit when ENFORCE + chargeable
   |-- call provider outside DB transaction
   |-- validate usage/content/schema
   |-- retry only when configured and useful
   |-- run CV/result finalizer when provided
   |-- settle once and store response payload
   |-- write usage log
   |
   v
Typed service result -> controller response
```

### Step 1: request identity

- `RequestIdFilter` supplies a request ID when available.
- `AiCreditHeaders` reads the request ID and `Idempotency-Key`.
- A missing request ID is replaced with a generated UUID.
- An idempotency key longer than 120 characters is rejected.
- Stored idempotency keys are scoped with SHA-256 by user and business flow through [`ScopedIdempotencyKey`](../../../src/main/java/com/aiinterview/platform/service/ai/credit/ScopedIdempotencyKey.java).

This prevents:

- user A replaying user B's request;
- an AI request colliding with a package purchase;
- reusing a purchase key for a different package without a conflict.

### Step 2: feature configuration

[`AiFeatureConfigService`](../../../src/main/java/com/aiinterview/platform/service/ai/credit/AiFeatureConfigService.java) is the server-side source of truth for:

- enabled/disabled state;
- billing mode: `OFF`, `SHADOW`, or `ENFORCE`;
- billing type: `FIXED` or `METERED`;
- provider and model;
- input/output limits;
- retry count and monthly limits.

Disabled or `OFF` features stop before provider invocation.

### Step 3: completed replay check

For an authenticated user with a nonblank idempotency key:

1. Search the user's completed `RESERVE` transaction.
2. Require a stored `response_payload`.
3. Deserialize the original `AiResponse`.
4. Pass it through the current handler parser.
5. Return `AiExecutionResult.idempotentReplay = true`.
6. Do not rate-limit, reserve, call the provider, or settle again.

An in-flight request is not replayed; the reservation path returns an AI request conflict instead.

### Step 4: rate limit and pricing

Rate limiting happens before any credit reservation. Pricing is then resolved by [`AiPricingService`](../../../src/main/java/com/aiinterview/platform/service/ai/credit/AiPricingService.java).

#### FIXED pricing

1. Read `AiFeatureConfig.priceKey`.
2. Remove an optional `FIXED:` prefix.
3. Query `AiPrice(provider = internal, model = priceKey, unit = FIXED_REQUEST)`.
4. The fixed price is the user charge for the request.
5. Provider token cost is zero for this billing type.

Example: feature key `SCAN_CV_UPLOAD` resolves the DB price row whose model/key is `SCAN_CV_UPLOAD`; it does not query a model named `FIXED:SCAN_CV_UPLOAD`.

#### METERED pricing

- Text requests load `TEXT_INPUT` and `TEXT_OUTPUT` rates for the configured provider/model.
- Audio requests load `AUDIO_SECOND` rates.
- Missing or negative prices fail closed before the provider call.
- The selected price IDs and rates are serialized into `price_snapshot`.

### Step 5: input construction and validation

The feature handler builds raw request data, but the template overwrites provider-controlled fields with server configuration:

- provider;
- model;
- system prompt when configured;
- output token limit;
- temperature;
- JSON response format.

Input size is estimated before reservation/provider call. Oversized input returns an error without creating a reservation.

## 4. Reserve flow

Reservation is used only when:

- billing mode is `ENFORCE`;
- feature is chargeable;
- an authenticated user exists;
- estimated reserve amount is greater than zero.

The call sequence is:

1. Estimate the maximum reserve from the actual first request.
2. Check the monthly paid-credit cap.
3. Ensure the current monthly period exists.
4. Migrate legacy credit before balance mutation.
5. Lock the user's `ai_credit_balance` row.
6. Check available balance.
7. Allocate grant first, then paid credit.
8. Increase `grant_held_micro` and/or `paid_held_micro`.
9. Insert one `RESERVE` transaction with period and allocation snapshot.

If balance or monthly cap is insufficient, the provider is not called.

## 5. Provider and validation flow

The provider call is made by [`OpenAiClient`](../../../src/main/java/com/aiinterview/platform/service/infra/OpenAiClient.java) through the request created by the template.

For every attempt:

1. Call the provider.
2. Parse provider response and usage.
3. Reject missing usage for metered requests.
4. Reject content-blocked output without retrying.
5. Retry truncated or invalid JSON output only when the feature retry budget allows it.
6. Add validation feedback to the next request.
7. Accumulate provider cost for all attempts.
8. Accept only the final valid result as the billable user result.

The current design intentionally leaves legacy transport retry optimization as a follow-up. The common template controls feature-level attempts; provider-specific legacy retry behavior may still exist.

## 6. Success and settlement flow

On a valid result:

1. CV flows run the success finalizer first so persistence succeeds before charging is finalized.
2. Calculate user charge from the winning attempt only.
3. Calculate provider cost independently from all attempts.
4. Write the usage log.
5. Serialize the provider response into `response_payload`.
6. Lock the reservation row with `PESSIMISTIC_WRITE`.
7. Release unused held credit.
8. Move charged amount from held to used, grant first then paid.
9. Create the settlement/usage ledger entry.
10. Store the balance-after value and return the typed result.

For `SHADOW` mode, the request may calculate `wouldChargeMicro` and log it, but it does not reserve or deduct user credit.

## 7. Failure, refund, expiry, and shortfall flows

### Provider or validation failure after reserve

The template catches the failure and calls `CreditLedgerService.refund(requestId)`:

- held grant/paid amounts are released;
- no user charge is finalized;
- the refund operation is idempotent;
- the original provider/validation error is returned.

### Actual cost below reserve

- Charge only the winning attempt's actual cost.
- Release the difference between reserved and billed amount.
- Keep ledger sum equal to balance.

### Actual cost above available balance

- Never make balance negative.
- Charge available amount only.
- Record the remainder as `SHORTFALL`.

### Expired reservation

[`AiCreditMaintenanceJob`](../../../src/main/java/com/aiinterview/platform/service/ai/credit/AiCreditMaintenanceJob.java) scans expired `RESERVED` rows and calls expiry handling. Expiry releases held credit and creates an idempotent terminal ledger transition.

### Settlement race

Reserve, settle, refund, and expire lock the balance/reservation rows. A second terminal transition becomes a no-op or conflict, preventing duplicate release or charge.

## 8. Credit purchase flow

Implemented in [`AiCreditServiceImpl`](../../../src/main/java/com/aiinterview/platform/service/payment/impl/AiCreditServiceImpl.java):

```text
POST /ai-credits/purchase/{packageId}
   |
   |-- validate Idempotency-Key
   |-- check existing purchase for same user/key/package
   |-- conflict if same key belongs to another package
   |-- load active package
   |-- calculate final wallet price
   |-- ensure monthly credit period
   |-- debit wallet with user-scoped purchase key
   |-- add credits to ai_credit_balance
   |-- write PURCHASE ledger entry
   v
success
```

The wallet debit and credit ledger update run inside the purchase transaction. Repeated confirmation with the same key does not add credit twice.

## 9. Balance and legacy migration flow

Balance requests call [`LegacyAiCreditMigrationService`](../../../src/main/java/com/aiinterview/platform/service/ai/credit/LegacyAiCreditMigrationService.java) before reading the new balance.

Migration sequence:

1. Lock the user row.
2. Lock/read the current new balance.
3. Read legacy ledger/usage rows.
4. Calculate signed legacy total.
5. Write a deterministic `LEGACY_MIGRATION` entry for each legacy row.
6. Update new balance by the exact micro-credit amount.
7. Write a cutover marker even when the legacy source is empty.
8. On rerun, verify the old rows have not changed and do not duplicate migration entries.

The old legacy tables remain for audit. The deprecated `/use` endpoint returns `400 USE_CREDIT_DEPRECATED` instead of mutating the old ledger.

## 10. CV request flows

### CV upload

1. Validate target position, file type, and 10 MB size limit.
2. Extract text.
3. Save the physical upload file.
4. Call `AiExecutionTemplate` with `SCAN_CV_UPLOAD`.
5. Parse the result.
6. Persist CV and skills in the success finalizer.
7. Settle only after persistence succeeds.
8. Delete the uploaded file if any later step fails.

### CV text parse

1. Validate nonblank text and target position.
2. Call `SCAN_CV_TEXT` through the template.
3. Persist parsed CV in the success finalizer.
4. Settle only after persistence succeeds.

## 11. Admin pricing flow

Admin-only pricing requests use [`AdminAiPricingController`](../../../src/main/java/com/aiinterview/platform/controller/admin/AdminAiPricingController.java):

- list prices with optional provider/model/unit filters;
- create a price after validating unit, nonnegative micro-price, and ISO-8601 effective time;
- update a price row;
- delete a price row;
- clear the in-memory pricing cache after mutation.

Every endpoint requires `ADMIN` role.

## 12. Database entities and ledger units

| Event | Table | Balance effect |
|---|---|---:|
| Monthly grant | `ai_credit_tx` + `ai_credit_period` | positive |
| Package purchase | `ai_credit_tx` + `ai_credit_balance` | positive |
| Reserve | `ai_credit_tx` + held fields | negative held amount |
| Successful usage | `ai_credit_tx` + used fields | final charge |
| Refund | `ai_credit_tx` + held release | restores held amount |
| Expiry | `ai_credit_tx` + period fields | releases held amount |
| Shortfall | `ai_credit_tx` | zero balance movement, records unpaid remainder |
| Replay | existing settled `RESERVE.response_payload` | no new balance movement |

Relevant schema files:

- [`V2026120401__ai_credit_metering.sql`](../../../src/main/resources/db/migration/V2026120401__ai_credit_metering.sql)
- [`V2026120402__ai_credit_consistency_columns.sql`](../../../src/main/resources/db/migration/V2026120402__ai_credit_consistency_columns.sql)
- [`V2026120403__ai_credit_period_consistency.sql`](../../../src/main/resources/db/migration/V2026120403__ai_credit_period_consistency.sql)

## 13. Important current boundary

The common template is the required path for migrated call sites. A code search should still be used when adding a new AI feature. In the current codebase, some older `AIQuestionServiceImpl` operations such as set generation and program-progress evaluation still call `OpenAiClient` directly; they should be migrated before the feature is considered fully closed under the “all AI call sites” requirement.

## 14. Related verification

Targeted credit test command:

```powershell
.\scripts\testcheck\run-credit-tests.ps1
```

Latest targeted result during this implementation: `53 tests successful, 0 failed`.

