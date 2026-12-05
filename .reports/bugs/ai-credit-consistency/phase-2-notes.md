# Phase 2 implementation notes: schema/build handoff

2026-12-04. Implementation working notes only; not the Phase 5 report. Scope: base migration and read-only environment discovery. No Java edits, Git merge/rebase, database SQL execution, or container changes performed by this worker.

## Base migration

- Moved with apply_patch: `V12__ai_credit_metering.sql` -> `V2026120401__ai_credit_metering.sql`. Updated its header to describe current configuration and integration ordering. DDL, prompts and seeds remain unchanged.
- Compared all six original HEAD entity mappings against this base: `AiFeatureConfig`, `AiPrice`, `AiCreditBalance`, `AiCreditPeriod`, `AiCreditTx`, `AiUsageLog`. Existing columns, lengths, nullability, primary/generated keys, relationships, declared unique constraints and indexes match by static inspection. String status/unit fields remain VARCHAR; BIGINT micro-credit amounts stay signed; optional usage user and nullable idempotency key are preserved. Date/time compatibility still requires real MySQL/Hibernate validation, particularly `AiPrice.effectiveFrom` (Instant).
- Working-tree entity additions from other workers are intentionally excluded. Parent owns `V2026120402` and final entity/schema validation. Observed additions so far: feature `billing_type VARCHAR(16) NOT NULL`; period `grant_held_micro`, `paid_held_micro`, `grant_expired_micro` (BIGINT NOT NULL); transaction `period VARCHAR(7)`, grant/paid reservation amounts and shortfall (BIGINT NOT NULL), requested billed/provider cost (nullable BIGINT). Re-read final entity definitions before authoring the follow-up.
- Existing eight seed features use FIXED price keys. Once `billing_type` is integrated, explicitly assign `FIXED` to these seeded features; do not let the entity's `METERED` default silently change billing. Keep SHADOW rollout and EXTRACT_JD_SKILLS non-chargeable. Since this base intentionally predates the column, put the explicit initialization in V2026120402 after adding it. If parent elects to introduce the column into the base before release, include `billing_type` explicitly in the base INSERT column list and all eight values, and retain an upgrade path for existing tables. Preserve administrator pricing choices when determining backfill scope.
- `CREATE TABLE IF NOT EXISTS` does not repair pre-existing tables. Follow-up DDL must handle missing fields on Hibernate-created installations. Price seeds currently overwrite matching historical rates on manual replay (`ON DUPLICATE KEY UPDATE price_micro_per_unit`); feature seeds and prompt updates preserve existing configuration. Do not use rerunning this base as a generic schema repair.

## Integration inventory and concrete path

Evidence is the cached local `origin/dev` ref at `1dba3fa84f85dab7a3e5b436fac2188dfcc7a1ca`; no fetch was performed.

| Version | Current branch | origin/dev | Unmerged JD branches |
|---|---|---|---|
| 11 | payos_wallet_tx_type | cv_target_position_id | cv_target_position_id |
| 12 | AI base (now moved) | payos_wallet_tx_type | question_set_bank |
| 13 | absent | baseline_schema | baseline_schema |
| 14 | absent | question_set_bank | jd_skill_set |
| 15 | absent | payment_credit_schema | moderation_action_published |
| 16 | absent | absent | question_enum_columns |

Inspected both local `feature/jd-bucket-recommend` and `fix/jd-publish-hardening` migration inventories.

1. Parent integration should retain dev's canonical V1..V15 filenames/content. Remove the obsolete branch V11 wallet migration when integrating dev; it collides with dev CV V11 and unconditionally alters a wallet table absent on a clean database. Dev V12 guards table existence, with V15 creating the table later. Renaming the AI migration alone does not make the current branch a valid clean Flyway baseline.
2. Do not import the JD branch's old V12 question bank alongside dev's V14. Preserve dev's V14 as canonical. Remap JD-only V14/V15 to unused versions in a separate coordinated integration (for example V17/V18 if still free), after checking their applied histories. JD V14's ADD COLUMN/ADD CONSTRAINT are unguarded despite the table creation guard.
3. Do not blindly carry JD V16 forward: its question_type ENUM is MCQ/SHORT_ANSWER/CODE/AUDIO, while dev V14 uses MCQ/ESSAY. Reconcile with the integrated entity enum and stored data, then implement only required corrections at a unique version. This is outside the AI base edit.
4. Apply the AI base at V2026120401 and parent-owned V2026120402 after canonical lower versions. Reserve further timestamp versions for later additions: after the timestamp migrations are recorded, newly introduced lower-numbered migrations may be ignored by default Flyway ordering. Avoid relying on out-of-order execution as an integration fix.
5. Integrate dev application settings deliberately: current branch has Flyway disabled/Hibernate update; dev has Flyway enabled/Hibernate validate plus baseline-on-migrate=true and baseline-version=10. Preserve the branch's ai.credit properties when reconciling configuration. Only enable the migration/validation path after the full migration set and follow-up match the integrated entities. Baseline version 10 is intended for an existing historical schema; it is not evidence that every arbitrary existing schema is compatible.
6. Verify the complete sequence on a new disposable MySQL 8 database, then boot with Hibernate validate. Separately verify upgrade from representative Hibernate-created schema and data; duplicate seed/backfill runs must not duplicate ledger value. Existing tests using ddl-auto=update do not prove migration/schema validity.

### Applied-history caveat

Renaming is safe only for unapplied migration history. If a database recorded the old AI V12, wallet V11, or JD versions, changing filenames leaves version/checksum/description conflicts with canonical dev history. Before deployment, inspect that database's `flyway_schema_history` and schema read-only, retain an audit/backup, and design an explicit environment-specific reconciliation with the owner. Do not delete history, run automatic repair, mark unrelated SQL as applied, or rerun the seed blindly. Manually applied SQL without Flyway history still needs schema/data reconciliation. No applied history was inspected or changed by this worker.

## Dev payment implications

- Dev V15 creates legacy `ai_credit_packages`, `ai_credit_ledger`, `ai_credit_usage`, wallets/transactions, payOS, escrow, withdrawals, mentor pricing and generated CVs; it also guards addition of users.interview_plan. It does not populate the new balance/transaction tables or migrate credit value.
- Keep legacy tables for the approved migration. Convert every signed ledger amount with BIGINT arithmetic (`CAST(amount AS SIGNED) * 1000000`), preserve totals, and use a stable source-row identity for repeat-safe import. Do not substitute the last balance_after or multiply a Java int before widening. Define treatment of anomalous negative legacy totals explicitly: the new balance has a nonnegative CHECK, so silently clamping would violate value preservation.
- Base alone has no dedicated legacy-source column. Parent follow-up/import implementation must agree on durable import identity and transaction boundaries, including coexistence with new reservations/grants. Do not double-credit existing new balances or sum the same source repeatedly.
- Inspected dev AiCreditServiceImpl still computes balance from legacy ledger and purchases via wallet debit plus legacy ledger insert. V15's direct-payOS comment does not mean AI credit purchases already use the new ledger. Integrate all purchase/payment-confirmation paths so debit/confirmation, one new-credit grant and deduplication are atomic; preserve package prices. Do not leave a legacy writer active after import/cutover.
- Dev V15 payOS purpose/reference/plan fields support broader payment behavior. Keep canonical payment migrations intact; do not replicate their legacy tables inside the AI base. IF NOT EXISTS will not add dev payment columns to already existing older payOS tables, so the upgrade verification must inspect that case too.

## Build/runtime availability and commands for parent

- `mvn` is absent from PATH. Repository `mvnw.cmd` expects `.mvn/lib/*` and MavenWrapperMain, but `.mvn` is absent, so this wrapper is unusable as checked out.
- Verified Maven 3.9.12 with Java 17.0.14 at `D:\Java\jdk-17` (existing JAVA_HOME). PATH's java entry points at Oracle's shim; use Maven's confirmed runtime.
- Sandbox Docker access failed (config/pipe permission denied). Repeated read-only checks outside the sandbox succeeded: Docker Desktop 4.95.0, Engine 29.8.2, desktop-linux context. Local mysql:8.0 image exists (`7dcddc01f13b`). Existing `ai-interview-db-1` is healthy and maps host 3307. Do not use it for destructive tests or migration application.
- Local mysql client is 8.0.43; Windows MySQL80 service is running. No database authentication, schema inspection, or live SQL attempted. The stopped Windows com.docker.service did not indicate unavailable Docker Desktop; actual daemon check succeeded.
- Read-only checks completed: Maven version; Docker version, ps and image inventory; mysql version; service status; migration/entity inspection; git diff --check. No compile/unit/integration run claimed by this worker while other workers are changing Java.

PowerShell commands (run from repository root; Maven/test execution may need environment approval outside the sandbox):

```powershell
$phase2Maven = 'C:\Users\LENOVO\.m2\wrapper\dists\apache-maven-3.9.12-bin\5nmfsn99br87k5d4ajlekdq10k\apache-maven-3.9.12\bin\mvn.cmd'
& $phase2Maven -version
& $phase2Maven -B -DskipTests compile
& $phase2Maven -B '-Dtest=AiPricingServiceTest,AiExecutionTemplateTest,CreditLedgerServiceTest,AiCreditMaintenanceJobTest,AiFeatureConfigServiceTest,OpenAiClientUsageParseTest' test
docker version
docker ps --format '{{.Names}} {{.Image}} {{.Status}} {{.Ports}}'
docker image ls mysql:8.0
mysql --version
```

For migration/concurrency verification, parent should use a dedicated Testcontainers MySQL fixture with a fresh database, Flyway enabled and Hibernate validate; add the final test class name to Maven's `-Dtest=...` selector once authored. Do not point it at configured application DB credentials or use compose up (which starts the existing named stack). Existing PersistenceTest starts MySQLContainer but explicitly passes Hibernate update, so passing that test alone cannot satisfy AC-13.
