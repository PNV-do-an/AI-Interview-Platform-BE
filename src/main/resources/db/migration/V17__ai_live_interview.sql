-- AI Live voice interview (Gemini Live): mode mới AI_LIVE thay cho phòng AVATAR cũ,
-- phiên gắn với CV đã phân tích và lưu interview context do BE dựng trước khi mở cuộc gọi.
-- Idempotent (guard INFORMATION_SCHEMA như V13) để áp được cả trên DB đã có một phần thay đổi.

ALTER TABLE `interview_sessions`
    MODIFY COLUMN `mode` ENUM('MOCK','KNOWLEDGE','AVATAR','AI_LIVE') COLLATE utf8mb4_unicode_ci NOT NULL;

SET @sql := IF(EXISTS(SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'interview_sessions' AND COLUMN_NAME = 'cv_id'), 'DO 0', 'ALTER TABLE `interview_sessions` ADD COLUMN `cv_id` BIGINT DEFAULT NULL');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := IF(EXISTS(SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'interview_sessions' AND COLUMN_NAME = 'context_json'), 'DO 0', 'ALTER TABLE `interview_sessions` ADD COLUMN `context_json` TEXT COLLATE utf8mb4_unicode_ci DEFAULT NULL');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := IF(EXISTS(SELECT 1 FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'interview_sessions' AND INDEX_NAME = 'idx_interview_sessions_cv_id'), 'DO 0', 'CREATE INDEX `idx_interview_sessions_cv_id` ON `interview_sessions` (`cv_id`)');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := IF(EXISTS(SELECT 1 FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'interview_sessions' AND CONSTRAINT_NAME = 'fk_interview_sessions_cv_id'), 'DO 0', 'ALTER TABLE `interview_sessions` ADD CONSTRAINT `fk_interview_sessions_cv_id` FOREIGN KEY (`cv_id`) REFERENCES `user_cv` (`id`) ON DELETE SET NULL');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
