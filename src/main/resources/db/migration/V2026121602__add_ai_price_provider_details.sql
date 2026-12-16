-- Keep internal micro-credit billing unchanged while storing provider list prices
-- for audit and admin visibility.
SET @has_provider_price := (
    SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_price'
      AND COLUMN_NAME = 'provider_price_usd_per_million'
);
SET @sql := IF(@has_provider_price = 0,
    'ALTER TABLE ai_price ADD COLUMN provider_price_usd_per_million DECIMAL(18,6) NULL',
    'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @has_currency := (
    SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_price'
      AND COLUMN_NAME = 'currency'
);
SET @sql := IF(@has_currency = 0,
    'ALTER TABLE ai_price ADD COLUMN currency VARCHAR(3) NOT NULL DEFAULT ''USD''',
    'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @has_source := (
    SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_price'
      AND COLUMN_NAME = 'pricing_source'
);
SET @sql := IF(@has_source = 0,
    'ALTER TABLE ai_price ADD COLUMN pricing_source VARCHAR(500) NULL',
    'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @has_notes := (
    SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_price'
      AND COLUMN_NAME = 'pricing_notes'
);
SET @sql := IF(@has_notes = 0,
    'ALTER TABLE ai_price ADD COLUMN pricing_notes VARCHAR(500) NULL',
    'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- Official Google AI pricing checked on 2026-12-08. Upsert also repairs an
-- environment where the earlier Gemini seed migration was not applied.
INSERT INTO ai_price
    (provider, model, unit, price_micro_per_unit, provider_price_usd_per_million,
     currency, pricing_source, pricing_notes, effective_from, created_at)
VALUES
    ('gemini', 'gemini-flash-lite-latest', 'TEXT_INPUT',  150, 0.30, 'USD',
     'https://ai.google.dev/gemini-api/docs/pricing',
     'Alias configured by the app; aligned to Gemini 3.5 Flash-Lite standard input',
     '2026-01-01 00:00:00', NOW(6)),
    ('gemini', 'gemini-flash-lite-latest', 'TEXT_OUTPUT', 600, 2.50, 'USD',
     'https://ai.google.dev/gemini-api/docs/pricing',
     'Alias configured by the app; aligned to Gemini 3.5 Flash-Lite standard output',
     '2026-01-01 00:00:00', NOW(6)),
    ('gemini', 'gemini-3.5-flash', 'TEXT_INPUT',  150, 1.50, 'USD',
     'https://ai.google.dev/gemini-api/docs/pricing',
     'Gemini 3.5 Flash standard input', '2026-01-01 00:00:00', NOW(6)),
    ('gemini', 'gemini-3.5-flash', 'TEXT_OUTPUT', 600, 9.00, 'USD',
     'https://ai.google.dev/gemini-api/docs/pricing',
     'Gemini 3.5 Flash standard output, including thinking tokens',
     '2026-01-01 00:00:00', NOW(6))
ON DUPLICATE KEY UPDATE
    price_micro_per_unit = VALUES(price_micro_per_unit),
    provider_price_usd_per_million = VALUES(provider_price_usd_per_million),
    currency = VALUES(currency), pricing_source = VALUES(pricing_source),
    pricing_notes = VALUES(pricing_notes);
