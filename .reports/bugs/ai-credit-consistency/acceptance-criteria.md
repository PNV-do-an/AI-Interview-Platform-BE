# AI credit consistency — approved acceptance criteria

- Type: bug
- Branch: feature/ai-credit-metering
- Slug: ai-credit-consistency
- Date: 2026-12-04
- Status: Approved for Phase 2 by user
- Final report (Phase 5): .reports/bugs/ai-credit-consistency/report.md

| ID | Given / When | Then |
|---|---|---|
| AC-01 | A credit package is purchased successfully | Update the new balance and ledger atomically; repeated payment confirmation cannot credit twice. |
| AC-02 | A user reads balance or executes AI | Use the same new balance; preserve balance and add balanceMicro (1 credit = 1,000,000 micro-credit). |
| AC-03 | Legacy data is migrated | Preserve each signed amount and total; reruns do not duplicate rows; retain old tables; /use returns 400 USE_CREDIT_DEPRECATED. |
| AC-04 | Same user/feature/idempotency key is submitted again | One execution; 409 while running, replay completed result; invalid keys return 400 and changed input returns 409. |
| AC-05 | Different users submit the same key | Never share reservations or results. |
| AC-06 | Settle/refund/expiry race | Exactly one terminal transition; no negative balance or duplicate release; ledger sum equals balance. |
| AC-07 | Month rolls over | Grant once, expire unused old grant, retain purchased credit; preserve reservation period and funding allocation. |
| AC-08 | Actual cost exceeds reserve/available credit | Never go negative; headers/logs/counters reflect actual charge; persist shortfall separately. |
| AC-09 | Pricing and usage are resolved | Explicit FIXED/METERED, fail closed on missing prices/invalid usage; provider cost is independent of user billing; prepare duration pricing. |
| AC-10 | Input or duration exceeds limits | Reject oversized input before reserve/provider; stop retries when request budget is exhausted and resolve reservation correctly. |
| AC-11 | AI succeeds but CV persistence fails | Do not finalize a charge for failed CV persistence; clean orphan upload files. |
| AC-12 | Settlement fails or reconciliation detects a mismatch | Durable retry/tracing; never falsely report a completed charge; alert on mismatch without inventing balance adjustments. |
| AC-13 | Schema is integrated | No conflicting migration versions; entity/schema alignment and disposable-database migration verification; no production migration execution. |
| AC-14 | Any remaining AI call site is executed | All remaining Java AI call sites use the common execution template, including configuration, rate limit, reserve, provider usage validation, settle/refund, and usage logging. No direct metered provider call remains. |
| AC-15 | Admin manages pricing | Admin APIs support listing, creating, updating, activating/deactivating, effective dating, and validating FIXED/METERED prices with authorization and audit-friendly responses. |
| AC-16 | Same AI request is retried | The system persists a replayable result envelope for every supported result type; a completed request with the same user/feature/key returns the original result without calling the provider again. In-flight requests return 409. |
| AC-17 | CV persistence fails after AI success | Credit settlement is not finalized for an unsuccessful CV persistence flow, and orphaned uploaded files are cleaned up safely and observably. |
| AC-18 | Retry/transport optimization | Not included in this phase; legacy transport behavior may remain unless required by the common metering flow. |

## Scope and decisions

- Preserve purchased value with exact multiplication by 1,000,000; do not change package prices.
- Snapshot reservation period and grant/paid allocation for rollover correctness.
- Migrate all remaining AI call sites in this delivery.
- Build the admin pricing API/UI in this delivery.
- Implement durable replay for all supported AI result types in this delivery.
- Treat CV persistence and orphan-upload cleanup as a separate implementation milestone within the delivery.
- Do not optimize all legacy retry/transport behavior in this delivery unless required to prevent duplicate metered calls.
- Verification: targeted unit tests, real-database concurrency/idempotency tests, migration and API contract checks. Record unavailable environment checks honestly.
- Follow feature-development phase checkpoints; no commit/push authorized. Final report only after Phase 5 approval.
