# CV Analyzer provider mismatch

1. Given a Gemini deployment and either untouched CV feature seed (`openai/gpt-4o-mini`, `METERED`, matching `FIXED:<feature>` price key), when scanning a CV, then its request uses the deployment's Gemini model and the existing fixed-request price; the database row is not mutated.
2. Given a customized CV feature or a non-CV feature, its provider/model/billing configuration remains unchanged.
3. Given both Gemini and legacy shared API keys, Gemini requests use `GEMINI_API_KEY`.
4. Given an OpenAI deployment, the existing seeded CV features remain OpenAI.
5. The deployed backend must be rebuilt/redeployed; a valid Gemini model/key and seeded fixed prices are prerequisites.
