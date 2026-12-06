-- Align existing AI credit period tables with the AiCreditPeriod entity.
-- This migration is idempotent so it works for both existing staging databases
-- and fresh databases created from the earlier AI credit migration.

SET @sql := IF((SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'ai_credit_period'
                  AND COLUMN_NAME = 'grant_held_micro') = 0,
    'ALTER TABLE ai_credit_period ADD COLUMN grant_held_micro BIGINT NOT NULL DEFAULT 0', 'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF((SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'ai_credit_period'
                  AND COLUMN_NAME = 'paid_held_micro') = 0,
    'ALTER TABLE ai_credit_period ADD COLUMN paid_held_micro BIGINT NOT NULL DEFAULT 0', 'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF((SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'ai_credit_period'
                  AND COLUMN_NAME = 'grant_expired_micro') = 0,
    'ALTER TABLE ai_credit_period ADD COLUMN grant_expired_micro BIGINT NOT NULL DEFAULT 0', 'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
