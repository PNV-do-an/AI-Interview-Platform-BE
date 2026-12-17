# CV Analyzer calls OpenAI model on Gemini endpoint

- Type: bug
- Scope: BE
- Repo: AI-Interview-Platform-BE
- Branch: `fix/vercel-backend-cors` (continuation of the active staging incident)
- Date: 2026-12-17
- Status: Partial (deployment pending)

## Requirement

CV Analyzer returns upstream 404 `models/gpt-4o-mini ... generateContent` on a Render service configured for Gemini.

## Acceptance criteria

See [acceptance-criteria.md](acceptance-criteria.md). Changes implemented but not verified on the live service.

## Diagnosis and implementation

The seed in `V2026120401__ai_credit_metering.sql` hardcodes `SCAN_CV_UPLOAD` and `SCAN_CV_TEXT` to `openai/gpt-4o-mini`. `AiExecutionTemplate` uses the per-feature database config, not global `AI_PROVIDER`/`AI_MODEL`, while `OpenAiClient` uses the global base URL. This mixes OpenAI model/transport with Gemini URL.

The user's later clarification requires Gemini-only across the deployment, not only CV Analyzer. See `.reports/bugs/gemini-only-provider/report.md` for the expanded implementation and test/deployment caveats. The two untouched CV seeds are included in that solution.

## Files

| File | Change |
| --- | --- |
| `src/main/java/com/aiinterview/platform/service/ai/credit/AiFeatureConfigService.java` | Scoped seed compatibility mapping. |
| `src/main/java/com/aiinterview/platform/service/infra/OpenAiClient.java` | Gemini key precedence. |
| `src/test/java/com/aiinterview/platform/service/ai/credit/AiFeatureConfigServiceTest.java` | Gemini/OpenAI/customized/non-CV regression coverage. |
| `src/test/java/com/aiinterview/platform/service/infra/OpenAiClientUsageParseTest.java` | Dedicated Gemini key precedence test. |
| `src/test/java/com/aiinterview/platform/service/ai/credit/AiExecutionTemplateTest.java` | Updated constructor fixture. |

## Review

- Critical/High: no known code findings; live deployment remains to be verified.
- Tradeoff: fixed price is the seeded 1-credit per request value; the current SHADOW billing mode does not debit users, but ENFORCE would use that fixed price. This compatibility fallback does not represent actual Gemini token costs. Configure `ai_price` and a dedicated Gemini feature config for metered billing.
- The condition requires the original price key and seed model; administrators can override it by configuring either feature explicitly.
- A Gemini key previously exposed in a screenshot must be revoked and rotated by its owner.

## Tests

- Targeted Maven/JDK 17 tests: 45 passed, 0 failed (see Gemini-only report).
- `git diff --check`: passed, only CRLF conversion warnings.
- `.\dev.ps1 restart -Build` could not run successfully: Docker Desktop Linux daemon unavailable.
- Live CV scan not attempted without authentication/deployment.

## Follow-ups

1. Rotate exposed API key; configure a valid `GEMINI_API_KEY` and confirm `AI_BASE_URL`/`AI_MODEL` on the effective Render service.
2. Verify `ai_price` has `internal/SCAN_CV_UPLOAD` and `internal/SCAN_CV_TEXT` `FIXED_REQUEST` rows (seeded by migration).
3. Run tests with Maven, deploy the backend, and retry `/cv-analyzer`. If the model alias is not supported by `generateContent`, choose one returned by Gemini `ListModels`.
