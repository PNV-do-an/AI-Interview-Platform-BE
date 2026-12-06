-- Adds fields introduced by the consistency fix to installations that already
-- created the credit tables from the base migration. Flyway is currently
-- disabled in this branch; run this together with the migration chain during
-- integration on a disposable database first.

SET @sql := IF((SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_feature_config' AND COLUMN_NAME = 'billing_type') = 0,
    'ALTER TABLE ai_feature_config ADD COLUMN billing_type VARCHAR(16) NOT NULL DEFAULT ''METERED''', 'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF((SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_credit_tx' AND INDEX_NAME = 'uk_ai_credit_tx_idempotency') > 0,
    'ALTER TABLE ai_credit_tx DROP INDEX uk_ai_credit_tx_idempotency', 'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF((SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_credit_tx' AND INDEX_NAME = 'uk_ai_credit_tx_user_idempotency') = 0,
    'ALTER TABLE ai_credit_tx ADD UNIQUE KEY uk_ai_credit_tx_user_idempotency (user_id, idempotency_key)', 'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

UPDATE ai_feature_config
SET billing_type = 'FIXED'
WHERE feature_code = 'AI_INTERVIEW_TRANSCRIBE';

SET @sql := IF((SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_credit_tx' AND COLUMN_NAME = 'response_payload') = 0,
    'ALTER TABLE ai_credit_tx ADD COLUMN response_payload LONGTEXT NULL', 'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF((SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_credit_tx' AND COLUMN_NAME = 'period') = 0,
    'ALTER TABLE ai_credit_tx ADD COLUMN period VARCHAR(7) NULL, ADD COLUMN grant_reserved_micro BIGINT NOT NULL DEFAULT 0, ADD COLUMN paid_reserved_micro BIGINT NOT NULL DEFAULT 0, ADD COLUMN shortfall_micro BIGINT NOT NULL DEFAULT 0, ADD COLUMN requested_billed_micro BIGINT NULL, ADD COLUMN provider_cost_micro BIGINT NULL', 'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
