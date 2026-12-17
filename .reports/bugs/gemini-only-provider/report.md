# Gemini-only AI provider

- Type: bug fix / deployment configuration
- Scope: BE
- Repo: AI-Interview-Platform-BE
- Branch: `fix/vercel-backend-cors` (active incident branch)
- Date: 2026-12-17
- Status: Partial (live deploy pending)

## Requirement

Use one Gemini model for all AI functions; do not depend on OpenAI credentials or silently route CV scans to an OpenAI model.

## Acceptance criteria

See [acceptance-criteria.md](acceptance-criteria.md). Implemented in code; live deployment not verified.

## Implementation

- `AiFeatureConfigService`: map the eight original OpenAI seeds to the single configured Gemini model in memory when global provider is Gemini. Preserve flags, prompts, rollout mode and existing DB data. Switch originally metered seeds to their seeded `internal` fixed-request price; the transcription seed already uses fixed pricing. Existing Gemini configs use the deployment model. Customized non-Gemini configs are not silently converted.
- `OpenAiClient`: Gemini requests use only `GEMINI_API_KEY`; reject OpenAI text requests in a Gemini deployment before network access. Gemini transcription uses the dedicated key and reports the actual Gemini model.
- `AdminSettingsServiceImpl`: provider-configured indicator respects the selected provider's key.
- `render.yaml`: declare Gemini provider, base URL, one model for `AI_MODEL` and `AI_EVAL_MODEL`, and a dashboard-managed Gemini secret. Remove OpenAI secret from the blueprint (old dashboard env may persist).
- Tests cover seeded features, alternate Gemini config, untouched OpenAI deployments, Gemini key precedence and fail-closed OpenAI request.

## Review and limitations

- Fixed price rows are seeded as 1 credit/request. SHADOW does not debit credits; ENFORCE would use the fixed rate. Real Gemini token metering requires explicit `ai_price` rows and a separately approved billing configuration.
- A customized non-Gemini feature fails clearly rather than calling OpenAI. Inspect all custom rows before switching any existing service to Gemini-only.
- The configured Gemini model must support `generateContent` and the audio formats used by transcription; the screenshot's model alias has not been verified against ListModels. Gemini Live voice uses a separate Live model by design, not `AI_MODEL`.
- Previously exposed API credentials must be revoked and replaced privately.

## Testing

- `git diff --check`: passed (line ending conversion warnings only).
- Targeted tests with temporary Maven 3.9.9 and JDK 17:
  `mvn -Dtest=AiFeatureConfigServiceTest,AiExecutionTemplateTest,OpenAiClientUsageParseTest,JwtCorsConfigurationTest test`
  → BUILD SUCCESS, 45 tests, 0 failures/errors/skips.
- Repository Maven wrapper JAR is missing. The system JDK 25 cannot compile the project's existing Lombok version, so tests used JDK 17.
- `.\dev.ps1 restart -Build`: blocked, Docker Desktop Linux daemon unavailable.
- No live test or deploy performed.

## Required deployment steps

1. Rotate exposed key; set `GEMINI_API_KEY` privately on Render. Remove `OPENAI_API_KEY` after all custom OpenAI features have been migrated or disabled.
2. Confirm effective Render environment: `AI_PROVIDER=gemini`, `AI_BASE_URL=https://generativelanguage.googleapis.com/v1beta`, `AI_MODEL=gemini-flash-lite-latest`, `AI_EVAL_MODEL=gemini-flash-lite-latest`; verify model support using ListModels.
3. Deploy/restart backend (staging auto-deploy is off). Check both `internal/SCAN_CV_UPLOAD` and `internal/SCAN_CV_TEXT` fixed-request prices exist, then retry CV Analyzer. Test other AI features separately.
