-- V2026120601: add payOS transaction columns introduced by the direct-purchase flow.
--
-- Root cause of the production startup failure:
--   Schema-validation: missing column [billing_cycle] in table [payos_transactions]
--
-- `payos_transactions` was created on the existing (TiDB/Render) database by an
-- earlier feature before the V15 migration existed. V15 uses CREATE TABLE IF NOT
-- EXISTS for this table, so on that database it became a no-op and the columns
-- added later (purpose, reference_id, plan_code, billing_cycle) were never added.
-- Hibernate then fails at ddl-auto=validate during startup.
--
-- Guard every ALTER with INFORMATION_SCHEMA so the migration is idempotent:
-- it is a no-op on fresh databases (where V15 already creates the full table)
-- and on databases that only miss a subset of the columns.

SET @sql := IF((SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'payos_transactions'
                  AND COLUMN_NAME = 'purpose') = 0,
    'ALTER TABLE `payos_transactions` ADD COLUMN `purpose` ENUM(''ORDER'',''PLAN'',''TOPUP'') DEFAULT NULL', 'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF((SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'payos_transactions'
                  AND COLUMN_NAME = 'reference_id') = 0,
    'ALTER TABLE `payos_transactions` ADD COLUMN `reference_id` bigint DEFAULT NULL', 'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF((SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'payos_transactions'
                  AND COLUMN_NAME = 'plan_code') = 0,
    'ALTER TABLE `payos_transactions` ADD COLUMN `plan_code` varchar(20) DEFAULT NULL', 'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF((SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'payos_transactions'
                  AND COLUMN_NAME = 'billing_cycle') = 0,
    'ALTER TABLE `payos_transactions` ADD COLUMN `billing_cycle` varchar(20) DEFAULT NULL', 'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
