# Bug 5: Validate AI output before settling credit

- Branch: `fix/bug-code-review-11-12-2026`
- Scope approved: move question/rubric validation inside the execution handler, before credit settlement; preserve existing pricing, reservation, retry limits and refund policy.

## Acceptance criteria

1. Given invalid JSON, non-object JSON, missing/empty/non-string questionText, when generating a question, then reject inside handler.parse before settlement.
2. Given missing/non-integer/out-of-range rubric scores, when evaluating, then reject inside handler.parse before settlement.
3. Given retry attempts exhausted, then the existing template refund policy applies and no successful settlement is recorded.
4. Given invalid output followed by valid output, then settle once using only the winning attempt usage; provider cost records both attempts.
5. Given valid output on the first attempt, then the existing pricing formula and response DTO are preserved.

## Implementation verification

- Added service tests using the real execution template with mocked provider/ledger boundaries for invalid output, retry, refund and winning-usage settlement.
- Attempted: `./mvnw.cmd -o -Dtest=FreeInterviewAssistantBillingTest,AiExecutionTemplateTest test`.
- Blocked before compilation: `ClassNotFoundException: org.apache.maven.wrapper.MavenWrapperMain`.
- Build/test pass is not established. Mock tests do not verify database transaction behavior.
