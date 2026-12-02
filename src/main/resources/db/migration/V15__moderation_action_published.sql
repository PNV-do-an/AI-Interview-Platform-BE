-- 013: JD do STAFF/ADMIN tự đăng không đi qua hàng chờ duyệt.
-- Cột action là ENUM nên phải mở rộng trước khi ghi giá trị PUBLISHED, nếu không
-- MySQL strict mode từ chối câu INSERT và cả POST/PUT JD bị rollback.
ALTER TABLE `job_moderation_records`
    MODIFY COLUMN `action` ENUM('SUBMITTED', 'RESUBMITTED', 'WITHDRAWN', 'APPROVED', 'REJECTED', 'PUBLISHED')
        COLLATE utf8mb4_unicode_ci NOT NULL;
