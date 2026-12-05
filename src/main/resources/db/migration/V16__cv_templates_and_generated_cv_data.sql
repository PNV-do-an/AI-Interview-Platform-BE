-- V16: CV templates (admin-managed) + structured builder data on generated CVs.
-- Idempotent: safe on both a fresh schema and an existing DB that already has generated_cvs.

CREATE TABLE IF NOT EXISTS `cv_templates` (
    `id` VARCHAR(50) NOT NULL,
    `name` VARCHAR(120) NOT NULL,
    `description` VARCHAR(500) NULL,
    `layout_key` VARCHAR(50) NOT NULL DEFAULT 'modern',
    `active` BOOLEAN NOT NULL DEFAULT TRUE,
    `sort_order` INT NOT NULL DEFAULT 0,
    `created_at` DATETIME(6) NULL,
    `updated_at` DATETIME(6) NULL,
    PRIMARY KEY (`id`),
    KEY `idx_cv_templates_active_sort` (`active`, `sort_order`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

INSERT IGNORE INTO `cv_templates`
    (`id`, `name`, `description`, `layout_key`, `active`, `sort_order`, `created_at`, `updated_at`)
VALUES
    ('classic', 'Classic', 'Bố cục cổ điển, trang trọng', 'classic', TRUE, 10, NOW(6), NOW(6)),
    ('modern', 'Modern', 'Bố cục hiện đại, phù hợp IT/Startup', 'modern', TRUE, 20, NOW(6), NOW(6)),
    ('minimal', 'Minimal', 'Gọn nhẹ, tập trung nội dung', 'minimal', TRUE, 30, NOW(6), NOW(6));

CREATE TABLE IF NOT EXISTS `generated_cvs` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `candidate_id` BIGINT NOT NULL,
    `template_id` VARCHAR(50) NOT NULL,
    `title` VARCHAR(255) NULL,
    `content` LONGTEXT NULL,
    `data` LONGTEXT NULL,
    `created_at` DATETIME(6) NULL,
    `updated_at` DATETIME(6) NULL,
    PRIMARY KEY (`id`),
    KEY `idx_generated_cvs_candidate` (`candidate_id`),
    CONSTRAINT `fk_generated_cvs_candidate` FOREIGN KEY (`candidate_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- DB cũ có thể đã có generated_cvs do ddl-auto tạo trước đây, chỉ thiếu cột data.
SET @sql := IF(
    EXISTS(SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'generated_cvs' AND COLUMN_NAME = 'data'),
    'DO 0',
    'ALTER TABLE `generated_cvs` ADD COLUMN `data` LONGTEXT NULL AFTER `content`'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
