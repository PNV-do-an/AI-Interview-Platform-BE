-- Account self-service: temporary deactivation, social password flag,
-- OAuth link management and notification preferences.
SET @has_deactivated_at := (
    SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users'
      AND COLUMN_NAME = 'deactivated_at'
);
SET @sql := IF(@has_deactivated_at = 0,
    'ALTER TABLE users ADD COLUMN deactivated_at DATETIME NULL',
    'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @has_password_set := (
    SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users'
      AND COLUMN_NAME = 'password_set'
);
SET @sql := IF(@has_password_set = 0,
    'ALTER TABLE users ADD COLUMN password_set TINYINT(1) NOT NULL DEFAULT 1',
    'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @has_google_unlinked := (
    SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users'
      AND COLUMN_NAME = 'google_unlinked'
);
SET @sql := IF(@has_google_unlinked = 0,
    'ALTER TABLE users ADD COLUMN google_unlinked TINYINT(1) NOT NULL DEFAULT 0',
    'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @has_github_unlinked := (
    SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users'
      AND COLUMN_NAME = 'github_unlinked'
);
SET @sql := IF(@has_github_unlinked = 0,
    'ALTER TABLE users ADD COLUMN github_unlinked TINYINT(1) NOT NULL DEFAULT 0',
    'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- No foreign keys on purpose: cleanup helpers used by tests delete users directly.
CREATE TABLE IF NOT EXISTS user_oauth_links (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    user_id           BIGINT       NOT NULL,
    provider          ENUM('GOOGLE','GITHUB') NOT NULL,
    provider_user_id  VARCHAR(255) NOT NULL,
    provider_email    VARCHAR(255) NULL,
    provider_username VARCHAR(255) NULL,
    linked_at         DATETIME     NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_oauth_user_provider (user_id, provider),
    UNIQUE KEY uk_oauth_provider_user (provider, provider_user_id),
    KEY idx_oauth_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS user_notification_preferences (
    user_id           BIGINT     NOT NULL,
    ai_match          TINYINT(1) NOT NULL DEFAULT 1,
    newsletter        TINYINT(1) NOT NULL DEFAULT 0,
    recruiter_visible TINYINT(1) NOT NULL DEFAULT 1,
    updated_at        DATETIME   NULL,
    PRIMARY KEY (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
