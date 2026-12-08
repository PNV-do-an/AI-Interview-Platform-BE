-- Add metered prices for the Gemini models configured in ai_feature_config.
-- Values are internal micro-credit units, matching the existing OpenAI defaults.
INSERT INTO ai_price (provider, model, unit, price_micro_per_unit, effective_from, created_at)
VALUES
    ('gemini', 'gemini-flash-lite-latest', 'TEXT_INPUT',  150, '2026-01-01 00:00:00', NOW(6)),
    ('gemini', 'gemini-flash-lite-latest', 'TEXT_OUTPUT', 600, '2026-01-01 00:00:00', NOW(6)),
    ('gemini', 'gemini-3.5-flash',        'TEXT_INPUT',  150, '2026-01-01 00:00:00', NOW(6)),
    ('gemini', 'gemini-3.5-flash',        'TEXT_OUTPUT', 600, '2026-01-01 00:00:00', NOW(6))
ON DUPLICATE KEY UPDATE price_micro_per_unit = VALUES(price_micro_per_unit);
