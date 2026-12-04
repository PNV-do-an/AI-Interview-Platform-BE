-- Chuyen cot wallet_transactions.type tu ENUM sang VARCHAR(40) de insert duoc cac gia
-- tri moi (PAYOS_TOPUP, PACKAGE_PURCHASE, AI_CREDIT_*, ...).
--
-- DB trang (CI/Testcontainers, DB moi): o buoc nay bang wallet_transactions CHUA ton tai
-- vi V13/V15 moi tao -> phai thanh no-op, neu khong Flyway fail va ca context Spring khong
-- len duoc. Tren DB cu da co bang thi van ALTER nhu truoc (idempotent, chay lai khong loi).
SET @has_table := (
  SELECT COUNT(*) FROM information_schema.tables
  WHERE table_schema = DATABASE() AND table_name = 'wallet_transactions'
);
SET @ddl := IF(@has_table > 0,
  'ALTER TABLE `wallet_transactions` MODIFY COLUMN `type` VARCHAR(40) NOT NULL',
  'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
