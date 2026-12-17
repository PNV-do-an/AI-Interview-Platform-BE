# Gemini-only staging deployment

1. Given `AI_PROVIDER=gemini`, every original AI feature seed resolves to provider Gemini and the one deployment `AI_MODEL`; no OpenAI transport is used.
2. Original seeded metered features switch to existing fixed-request price rows instead of using unconfigured or invented Gemini token prices; existing billing mode remains unchanged.
3. Gemini-only deployment rejects any remaining OpenAI-configured text feature before an HTTP request.
4. Gemini requests and audio transcription require `GEMINI_API_KEY`, never silently use `OPENAI_API_KEY`; audio response metadata reports the Gemini model.
5. Staging Render blueprint declares the single Gemini model for both normal and evaluation settings, the Gemini base URL, and a separately supplied secret.
6. An OpenAI-configured deployment retains its original behavior; user must deploy and verify the effective Render environment.
