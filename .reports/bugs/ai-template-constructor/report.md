# Fix AI execution template test constructor mismatch

- Type: bug
- Branch: `fix/bug-code-review-11-12-2026`
- Slug: `ai-template-constructor`
- Date: 2026-12-12
- Status: In Progress — targeted local verification passed; full CI verification pending.

## 1. Requirement

Fix the CI test compilation failure in `FreeInterviewAssistantBillingTest` after integrating the latest target branch, and report the cause, change and verification evidence.

## 2. Acceptance Criteria

| Criterion | Result |
|---|---|
| Fixture supplies all nine current constructor parameters | Pass — both selected test sources compiled |
| Runtime settings are deterministic for billing tests | Pass — empty admin prompt and SMART_EVALUATOR_V2_5 configured explicitly |
| Invalid output still retries/refunds without successful settlement | Pass — selected billing tests |
| Valid retry charges only the winning attempt | Pass — selected billing tests |
| Existing execution template regression tests pass | Pass — selected execution template tests |
| Full Maven suite on CI Java 17 passes | Pending |

## 3. Implementation Summary

The CI log for PR #48 checked out synthetic merge `3e229e7c6d864dab45f70168ebfb7c06898272c5`, combining fix head `5cfc6d48b4d4981e3dc3c9eb2d8b1176392ac5cb` with target commit `a7b6e1c314a65f1d297479b7be4e37bf9b2dcaef`.

The fix branch's original template had seven constructor arguments. The target branch introduced `AiRuntimeSettings` and `AIConfig`, making nine arguments. The new billing fixture still called the seven-argument constructor, so Java rejected it during `testCompile`. This is a source integration mismatch, not a failure of Spring dependency injection: the fixture invokes `new` directly.

Merged `origin/dev` into the existing fix branch (merge commit `46a675a`). Updated the fixture to supply a mocked runtime settings object and a real AIConfig object before the handler list, following the existing execution template tests. Runtime settings use an empty custom prompt and SMART_EVALUATOR_V2_5; AIConfig has the normal gpt-4o-mini default model.

No compatibility constructor, reflection-based constructor selection or null dependency fallback was added to production code. Existing uncommitted changes, including Withdrawal.java, were preserved.

## 4. File Changes

| Status | File |
|---|---|
| M | src/test/java/com/aiinterview/platform/service/ai/FreeInterviewAssistantBillingTest.java |
| A | .reports/bugs/ai-template-constructor/report.md |

The merge also imports the target branch's existing changes; those are not newly authored fixes for this constructor issue.

## 5. Review Results

### Security Review

The authored fix changes only test dependency setup and documentation. No endpoint, authorization, production pricing or credential handling changes.

### Code Review

The fixture matches the current constructor and explicitly configures the runtime dependencies used by request generation. Selected billing and template regression tests passed. No additional required change identified in this fixture correction; full-suite approval remains pending CI.

## 6. Testing Results

### Unit Tests

The local Maven wrapper remains unusable because MavenWrapperMain is missing. The repository provides an alternative javac/JUnit harness under `scripts/testcheck/`.

The first selective rebuild used the environment's JDK 26 and failed inside Lombok 1.18.36 (`TypeTag.UNKNOWN`). Repeated with the installed JDK 21 using JAVA_HOME only for the test command process; no persistent machine configuration was changed.

```powershell
$env:JAVA_HOME = 'C:/Program Files/Eclipse Adoptium/jdk-21.0.9.10-hotspot'
.\scripts\testcheck\rebuild-main.ps1 -SourceList 'src/main/java/com/aiinterview/platform/service/admin/AiRuntimeSettings.java,src/main/java/com/aiinterview/platform/config/AIConfig.java,src/main/java/com/aiinterview/platform/service/ai/credit/AiExecutionTemplate.java,src/main/java/com/aiinterview/platform/service/ai/FreeInterviewAssistantService.java'
.\scripts\testcheck\compile-and-run.ps1 -SourceList 'src/test/java/com/aiinterview/platform/service/ai/FreeInterviewAssistantBillingTest.java,src/test/java/com/aiinterview/platform/service/ai/credit/AiExecutionTemplateTest.java' -TestList 'com.aiinterview.platform.service.ai.FreeInterviewAssistantBillingTest,com.aiinterview.platform.service.ai.credit.AiExecutionTemplateTest'
```

Results: selective production rebuild exit 0; test compilation and execution exit 0; 27 tests found, 27 successful, 0 failed/skipped/aborted. `git diff --check` also passed before reporting.

This harness selectively rebuilds four production sources against existing target/classes and cached dependencies. It does not perform a clean build of all sources, run database integration tests or reproduce CI's Java 17 environment.

### API Tests

Not applicable to this test-only constructor correction; no API contract was changed by it.

## 7. Open Issues / Follow-ups

- Run the full Maven clean test workflow on CI Java 17 after updating the PR.
- Keep this fix distinct from a separate repair of the local Maven wrapper/JDK setup.
- Change status to Completed only after required CI checks pass.
