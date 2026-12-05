-- V15: schema cho thanh toan truc tiep payOS, vi/escrow, AI credit va CV generate.
--
-- V13 baseline duoc dump tu DB dev truoc khi cac feature nay duoc merge, nen thieu bang.
-- Tren DB trang (CI/Testcontainers) flyway chay V1..V15 lien mach -> phai tu tao day du,
-- neu khong Hibernate (ddl-auto=validate) fail ngay khi khoi dong: "Missing table".
--
-- Moi bang deu dung IF NOT EXISTS: tren DB da co bang (ddl-auto tao truoc do) file nay
-- la no-op. Cot khop voi mapping entity trong com.aiinterview.platform.model.entity.

-- ---------------------------------------------------------------------------
-- 1. Vi tien (Wallet / WalletTransaction)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `wallets` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `available_balance` bigint NOT NULL DEFAULT 0,
  `pending_balance` bigint NOT NULL DEFAULT 0,
  `escrow_balance` bigint NOT NULL DEFAULT 0,
  `created_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wallets_user` (`user_id`),
  CONSTRAINT `fk_wallets_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- type la VARCHAR chu khong phai ENUM: them loai giao dich moi khong phai ALTER enum
-- (xem V12 - ENUM lam insert PAYOS_TOPUP bi "Data truncated").
CREATE TABLE IF NOT EXISTS `wallet_transactions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `type` varchar(40) NOT NULL,
  `amount` bigint NOT NULL,
  `balance_after` bigint NOT NULL,
  `reference_type` varchar(60) DEFAULT NULL,
  `reference_id` bigint DEFAULT NULL,
  `idempotency_key` varchar(120) DEFAULT NULL,
  `description` varchar(500) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `idx_wt_idempotency` (`idempotency_key`),
  KEY `idx_wt_user` (`user_id`),
  CONSTRAINT `fk_wallet_transactions_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------------
-- 2. Giao dich payOS (audit log thanh toan)
-- ---------------------------------------------------------------------------
-- Cot enum deu dung MySQL ENUM dung voi @Enumerated(EnumType.STRING) + MySQLDialect cua
-- Hibernate 6 (ddl-auto=validate so sanh ca kieu enum).
CREATE TABLE IF NOT EXISTS `payos_transactions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `order_code` bigint NOT NULL,
  `amount` bigint NOT NULL,
  `description` varchar(20) DEFAULT NULL,
  `purpose` enum('ORDER','PLAN','TOPUP') DEFAULT NULL,
  `reference_id` bigint DEFAULT NULL,
  `plan_code` varchar(20) DEFAULT NULL,
  `billing_cycle` varchar(20) DEFAULT NULL,
  `status` enum('PENDING','SUCCESS','FAILED') NOT NULL,
  `payment_link_id` varchar(64) DEFAULT NULL,
  `reference` varchar(64) DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `idx_payos_order_code` (`order_code`),
  KEY `idx_payos_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------------
-- 3. Escrow booking + rut tien (mentor)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `escrow_bookings` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `amount` bigint NOT NULL,
  `mentor_amount` bigint NOT NULL,
  `commission_amount` bigint NOT NULL,
  `commission_rate` decimal(5,4) NOT NULL,
  `status` enum('HELD','RELEASED','REFUNDED_FULL','REFUNDED_PARTIAL','CANCELLED') NOT NULL,
  `held_at` datetime(6) DEFAULT NULL,
  `released_at` datetime(6) DEFAULT NULL,
  `complaint_deadline` datetime(6) DEFAULT NULL,
  `cancel_reason` varchar(500) DEFAULT NULL,
  `idempotency_key` varchar(60) DEFAULT NULL,
  `candidate_id` bigint NOT NULL,
  `mentor_id` bigint NOT NULL,
  `slot_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `fk_escrow_candidate` (`candidate_id`),
  KEY `fk_escrow_mentor` (`mentor_id`),
  KEY `fk_escrow_slot` (`slot_id`),
  CONSTRAINT `fk_escrow_candidate` FOREIGN KEY (`candidate_id`) REFERENCES `users` (`id`),
  CONSTRAINT `fk_escrow_mentor` FOREIGN KEY (`mentor_id`) REFERENCES `users` (`id`),
  CONSTRAINT `fk_escrow_slot` FOREIGN KEY (`slot_id`) REFERENCES `interview_slots` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `withdrawals` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `amount` bigint NOT NULL,
  `status` enum('PENDING','APPROVED','REJECTED','PAID') NOT NULL,
  `bank_name` varchar(100) DEFAULT NULL,
  `account_number` varchar(50) DEFAULT NULL,
  `account_holder` varchar(120) DEFAULT NULL,
  `admin_note` varchar(500) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `processed_at` datetime(6) DEFAULT NULL,
  `mentor_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `fk_withdrawals_mentor` (`mentor_id`),
  CONSTRAINT `fk_withdrawals_mentor` FOREIGN KEY (`mentor_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `mentor_pricing` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `min_price` bigint NOT NULL DEFAULT 0,
  `max_price` bigint NOT NULL,
  `hourly_rate` bigint NOT NULL DEFAULT 0,
  `level` varchar(30) DEFAULT NULL,
  `featured` bit(1) NOT NULL DEFAULT b'0',
  `updated_at` datetime(6) DEFAULT NULL,
  `mentor_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_mentor_pricing_mentor` (`mentor_id`),
  CONSTRAINT `fk_mentor_pricing_mentor` FOREIGN KEY (`mentor_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------------
-- 4. AI credit (goi credit, so cai, quota ngay)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `ai_credit_packages` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(255) NOT NULL,
  `description` varchar(1000) DEFAULT NULL,
  `price` bigint NOT NULL,
  `credits` int NOT NULL,
  `discount_percent` int NOT NULL DEFAULT 0,
  `validity_days` int NOT NULL DEFAULT 365,
  `active` bit(1) NOT NULL DEFAULT b'1',
  `created_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `ai_credit_ledger` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `type` enum('PURCHASE','USAGE','REFUND','BONUS') NOT NULL,
  `amount` int NOT NULL,
  `balance_after` int NOT NULL,
  `reference_type` varchar(60) DEFAULT NULL,
  `reference_id` bigint DEFAULT NULL,
  `description` varchar(500) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `fk_ai_credit_ledger_user` (`user_id`),
  CONSTRAINT `fk_ai_credit_ledger_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `ai_credit_usage` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `usage_date` date NOT NULL,
  `count` int NOT NULL DEFAULT 0,
  `daily_limit` int NOT NULL DEFAULT 0,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_credit_usage_user_date` (`user_id`, `usage_date`),
  CONSTRAINT `fk_ai_credit_usage_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------------
-- 5. CV generate (template + noi dung)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `generated_cvs` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `template_id` varchar(255) NOT NULL,
  `title` varchar(255) DEFAULT NULL,
  `content` text,
  `created_at` datetime(6) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `candidate_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `fk_generated_cvs_candidate` (`candidate_id`),
  CONSTRAINT `fk_generated_cvs_candidate` FOREIGN KEY (`candidate_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------------
-- 6. Cot con thieu tren bang cu (entity da map nhung chua co migration)
-- ---------------------------------------------------------------------------
SET @sql := IF(EXISTS(SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users' AND COLUMN_NAME = 'interview_plan'), 'DO 0', 'ALTER TABLE `users` ADD COLUMN `interview_plan` ENUM(''FREE'',''NORMAL'',''ADVANCED'') NOT NULL DEFAULT ''FREE''');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
