# AI Credit Consistency

- Type: bug
- Branch: feature/ai-credit-metering
- Slug: ai-credit-consistency
- Date: 2026-12-06
- Status: In Progress

## 1. Requirement

Make AI credit balance, payment, metering, pricing, replay, CV persistence, and legacy migration consistent across all AI call sites without optimizing legacy transport retry behavior in this phase.

## 2. Acceptance Criteria

| ID | Status | Notes |
|---|---|---|
| AC-01 | Pass | Purchase and credit ledger updates are transactional and idempotent. |
| AC-02 | Pass | Balance uses `ai_credit_balance`; responses include micro-credit balance. |
| AC-03 | Pass | Legacy migration is rerunnable and `/use` returns `USE_CREDIT_DEPRECATED`. |
| AC-04 | Pass | In-flight conflicts and completed replay are handled; invalid keys are rejected. |
| AC-05 | Pass | Idempotency keys are scoped by user and business flow. |
| AC-06 | Pass | Reservation settlement, refund, and expiry use locked rows and idempotent transitions. |
| AC-07 | Pass | Monthly grant, rollover, and grant/paid allocation are persisted. |
| AC-08 | Pass | Shortfall is recorded without allowing a negative balance. |
| AC-09 | Pass | FIXED/METERED pricing, fixed price keys, usage validation, and price snapshots are implemented. |
| AC-10 | Pass | Input limits and retry budget handling are enforced by the common template. |
| AC-11 | Pass | CV persistence runs before final settlement and upload cleanup is guarded. |
| AC-12 | Partial | Settlement tracing and maintenance cleanup exist; full durable settlement retry/reconciliation remains follow-up. |
| AC-13 | Partial | Migration scripts and entity alignment exist; disposable real-database verification was unavailable. |
| AC-14 | Pass | Remaining Java AI call sites were routed through the common execution template. |
| AC-15 | Partial | Admin pricing API exists with authorization and validation; admin UI and live API contract test remain. |
| AC-16 | Pass | Completed AI responses are stored and replayed without another provider call. |
| AC-17 | Pass | CV finalization and safe orphan-file cleanup are implemented. |
| AC-18 | Pass | Legacy transport retry optimization remains explicitly out of scope. |

## 3. Implementation Summary

- Unified payment balance, AI balance, ledger settlement, and legacy migration.
- Added pessimistic locking and idempotent settlement/refund/expiry behavior.
- Migrated remaining AI call sites to `AiExecutionTemplate`.
- Added FIXED pricing lookup by feature price key, metered pricing, snapshots, and cache invalidation.
- Added durable response payload storage and replay handling.
- Added CV finalization before charging and safe upload cleanup.
- Added admin-only AI pricing CRUD API.
- Scoped idempotency keys by user and flow using SHA-256; reused purchase keys for another package now return conflict.

## 4. File Changes

| Status | File / area |
|---|---|
| A | `src/main/java/com/aiinterview/platform/controller/admin/AdminAiPricingController.java` |
| A/M | `src/main/java/com/aiinterview/platform/service/ai/credit/*` |
| M | `src/main/java/com/aiinterview/platform/service/payment/impl/AiCreditServiceImpl.java` |
| M | `src/main/java/com/aiinterview/platform/service/document/impl/CvServiceImpl.java` |
| M | `src/main/java/com/aiinterview/platform/service/interview/impl/AIQuestionServiceImpl.java` |
| M | `src/main/java/com/aiinterview/platform/service/ai/FreeInterviewAssistantService.java` |
| M | `src/main/java/com/aiinterview/platform/service/infra/OpenAiClient.java` |
| M | `src/main/java/com/aiinterview/platform/model/entity/AiCreditTx.java` |
| A/M | `src/main/resources/db/migration/V2026120401__ai_credit_metering.sql` and `V2026120402__ai_credit_consistency_columns.sql` |
| M | Targeted credit and provider tests under `src/test/java/...` |

## 5. Review Results

### Security Review

- Admin pricing endpoints require `ADMIN` role.
- User-scoped and flow-scoped idempotency prevents cross-user replay and AI/purchase key collisions.
- No secrets or provider credentials were added to source or reports.
- Pricing and replay payloads remain server-controlled.

### Code Review

- High-severity idempotency findings were fixed in commit `34e7f58`.
- Remaining accepted follow-ups:
  - pricing cache can retain a price for up to 60 seconds around an `effectiveFrom` boundary;
  - legacy `hasPurchase(String)` is unused and should be removed or migrated before reuse;
  - Flyway is disabled, so migration execution must be handled by deployment integration.

## 6. Testing Results

### Unit Tests

- Command: `.\scripts\testcheck\run-credit-tests.ps1`
- Result: 53 tests found, 53 successful, 0 failed.
- Additional coverage includes scoped idempotency and package-key conflict regression tests.

### API Tests

| Endpoint | Method | Expected | Actual | Result |
|---|---|---|---|---|
| `/api/v1/ai-credits/balance` | GET | Authenticated balance response | Not executed; no running server/database session | Not verified |
| `/api/v1/ai-credits/purchase/{packageId}` | POST | Idempotent purchase | Not executed; no HTTP test fixture or running server | Not verified |
| `/api/v1/admin/ai-pricing` | GET/POST/PUT/DELETE | Admin-only pricing CRUD | Not executed; no HTTP test fixture or running server | Not verified |

## 7. Open Issues / Follow-ups

- Add and run real-database migration verification, including the unique-key change.
- Add API contract/integration tests for balance, purchase, and admin pricing endpoints.
- Build the admin pricing UI if it remains required by the product scope.
- Replace the 60-second pricing cache with effective-date-aware invalidation.
- Complete durable settlement retry/reconciliation as a separate reliability phase.
- Keep legacy provider transport retry optimization out of this phase.
