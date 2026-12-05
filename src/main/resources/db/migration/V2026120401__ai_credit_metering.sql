-- V2026120401: AI credit metering (base schema).
--
-- This branch currently disables Flyway and uses Hibernate ddl-auto=update.
-- Integration must retain origin/dev's Flyway migration chain before enabling
-- Flyway and ddl-auto=validate. This version avoids dev/JD numeric collisions.
-- Phase 2 additions belong in V2026120402, after this existing-fields baseline.
--
-- Đơn vị: micro-credit (µc), 1 credit = 1_000_000 µc. Mọi số tiền là BIGINT nguyên.
-- Giá seed dưới đây là GIÁ TẠM để chạy shadow mode, admin sẽ chỉnh ở mốc sau.

-- ---------------------------------------------------------------------------
-- 1. Cấu hình theo feature
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_feature_config (
    feature_code VARCHAR(60) NOT NULL,
    provider VARCHAR(20) NULL,
    model VARCHAR(80) NULL,
    system_prompt TEXT NULL,
    max_output_tokens INT NULL,
    max_input_tokens INT NULL,
    max_attempts INT NULL,
    temperature DOUBLE NULL,
    chargeable BIT(1) NOT NULL DEFAULT b'0',
    billing_mode VARCHAR(16) NOT NULL DEFAULT 'SHADOW',
    billing_type VARCHAR(16) NOT NULL DEFAULT 'METERED',
    enabled BIT(1) NOT NULL DEFAULT b'1',
    price_key VARCHAR(80) NULL,
    config_version INT NULL DEFAULT 1,
    updated_at DATETIME(6) NULL,
    PRIMARY KEY (feature_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------------
-- 2. Bảng giá (không hồi tố: giao dịch lưu snapshot)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_price (
    id BIGINT NOT NULL AUTO_INCREMENT,
    provider VARCHAR(20) NOT NULL,
    model VARCHAR(80) NOT NULL,
    unit VARCHAR(20) NOT NULL,
    price_micro_per_unit BIGINT NOT NULL,
    effective_from DATETIME(6) NOT NULL,
    created_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_price_key (provider, model, unit, effective_from)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------------
-- 3. Số dư + kỳ tháng
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_credit_balance (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    balance_micro BIGINT NOT NULL DEFAULT 0,
    version BIGINT NULL,
    updated_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_credit_balance_user (user_id),
    CONSTRAINT fk_ai_credit_balance_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT chk_ai_credit_balance_non_negative CHECK (balance_micro >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS ai_credit_period (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    period VARCHAR(7) NOT NULL,
    granted_micro BIGINT NOT NULL DEFAULT 0,
    grant_used_micro BIGINT NOT NULL DEFAULT 0,
    paid_used_micro BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NULL,
    updated_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_credit_period_user_period (user_id, period),
    CONSTRAINT fk_ai_credit_period_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------------
-- 4. Sổ cái + usage log
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_credit_tx (
    id BIGINT NOT NULL AUTO_INCREMENT,
    request_id VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(120) NULL,
    entry_type VARCHAR(20) NOT NULL,
    amount_micro BIGINT NOT NULL,
    balance_after_micro BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    price_snapshot TEXT NULL,
    expires_at DATETIME(6) NULL,
    user_id BIGINT NOT NULL,
    feature_code VARCHAR(60) NULL,
    period VARCHAR(7) NULL,
    grant_reserved_micro BIGINT NOT NULL DEFAULT 0,
    paid_reserved_micro BIGINT NOT NULL DEFAULT 0,
    shortfall_micro BIGINT NOT NULL DEFAULT 0,
    requested_billed_micro BIGINT NULL,
    provider_cost_micro BIGINT NULL,
    response_payload LONGTEXT NULL,
    created_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_credit_tx_request_entry (request_id, entry_type),
    UNIQUE KEY uk_ai_credit_tx_idempotency (idempotency_key),
    KEY idx_ai_credit_tx_request (request_id),
    KEY idx_ai_credit_tx_user (user_id),
    KEY idx_ai_credit_tx_status_expires (status, expires_at),
    CONSTRAINT fk_ai_credit_tx_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS ai_usage_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    request_id VARCHAR(64) NOT NULL,
    user_id BIGINT NULL,
    feature_code VARCHAR(60) NOT NULL,
    attempt INT NOT NULL DEFAULT 1,
    sub_call_index INT NOT NULL DEFAULT 0,
    provider VARCHAR(20) NULL,
    model VARCHAR(80) NULL,
    input_tokens INT NULL,
    output_tokens INT NULL,
    provider_cost_micro BIGINT NULL,
    billed_micro BIGINT NULL,
    would_charge_micro BIGINT NULL,
    outcome VARCHAR(30) NULL,
    finish_reason VARCHAR(60) NULL,
    mode VARCHAR(20) NULL,
    duration_ms BIGINT NULL,
    usage_estimated BIT(1) NOT NULL DEFAULT b'0',
    created_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    KEY idx_ai_usage_log_request (request_id),
    KEY idx_ai_usage_log_feature (feature_code),
    CONSTRAINT fk_ai_usage_log_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------------
-- 5. Seed 8 feature (idempotent: chạy lại không nhân đôi)
--    billing_mode=SHADOW cho tất cả; chỉ EXTRACT_JD_SKILLS là không tính tiền.
--    system_prompt để NULL ở bước INSERT rồi điền ở mục 5b — tránh nhân đôi
--    prompt dài và không ghi đè prompt admin đã sửa.
-- ---------------------------------------------------------------------------
INSERT INTO ai_feature_config
    (feature_code, provider, model, system_prompt, max_output_tokens, max_input_tokens,
    max_attempts, temperature, chargeable, billing_mode, billing_type, enabled, price_key, config_version, updated_at)
VALUES
    ('SCAN_CV_UPLOAD',          'openai', 'gpt-4o-mini', NULL, 2048, 32000, 2, 0.3, b'1', 'SHADOW', 'METERED', b'1', 'FIXED:SCAN_CV_UPLOAD',          1, NOW(6)),
    ('SCAN_CV_TEXT',            'openai', 'gpt-4o-mini', NULL, 2048, 32000, 2, 0.3, b'1', 'SHADOW', 'METERED', b'1', 'FIXED:SCAN_CV_TEXT',            1, NOW(6)),
    ('EXTRACT_JD_SKILLS',       'openai', 'gpt-4o-mini', NULL, 2048, 32000, 2, 0.3, b'0', 'SHADOW', 'METERED', b'1', 'FIXED:EXTRACT_JD_SKILLS',       1, NOW(6)),
    ('STUDY_GENERATE_QUESTIONS','openai', 'gpt-4o-mini', NULL, 2048, 32000, 2, 0.3, b'1', 'SHADOW', 'METERED', b'1', 'FIXED:STUDY_GENERATE_QUESTIONS',1, NOW(6)),
    ('STUDY_EVAL_ANSWER',       'openai', 'gpt-4o-mini', NULL, 2048, 32000, 2, 0.3, b'1', 'SHADOW', 'METERED', b'1', 'FIXED:STUDY_EVAL_ANSWER',       1, NOW(6)),
    ('AI_INTERVIEW_QUESTION',   'openai', 'gpt-4o-mini', NULL, 2048, 32000, 2, 0.3, b'1', 'SHADOW', 'METERED', b'1', 'FIXED:AI_INTERVIEW_QUESTION',   1, NOW(6)),
    ('AI_INTERVIEW_EVALUATE',   'openai', 'gpt-4o-mini', NULL, 2048, 32000, 2, 0.3, b'1', 'SHADOW', 'METERED', b'1', 'FIXED:AI_INTERVIEW_EVALUATE',   1, NOW(6)),
    ('AI_INTERVIEW_TRANSCRIBE', 'openai', 'whisper-1',    NULL, 2048, 32000, 2, 0.3, b'1', 'SHADOW', 'METERED', b'1', 'FIXED:AI_INTERVIEW_TRANSCRIBE', 1, NOW(6))
ON DUPLICATE KEY UPDATE feature_code = VALUES(feature_code);

UPDATE ai_feature_config
SET billing_type = 'FIXED'
WHERE feature_code = 'AI_INTERVIEW_TRANSCRIBE';

-- ---------------------------------------------------------------------------
-- 5b. System prompt cho 3 feature đã chuyển sang khung credit (MỐC 2b).
--     Nội dung chuyển nguyên văn phần instruction trước đây nằm trong
--     OpenAiClient (buildCvAnalysisPrompt / buildJdSkillPrompt).
--     Chỉ điền khi đang NULL: giữ nguyên prompt do admin tuỳ biến.
--     Handler vẫn có hằng mặc định cùng nội dung nếu DB thiếu cấu hình.
-- ---------------------------------------------------------------------------
UPDATE ai_feature_config
SET system_prompt = 'Analyze the following CV/resume and extract structured information.

Return a JSON object with exactly these fields:
{
  "skills": [
    {"name": "Java", "proficiency": "ADVANCED", "years": 3},
    {"name": "Spring Boot", "proficiency": "INTERMEDIATE", "years": 2}
  ],
  "experience": [
    {
      "company": "ABC Corp",
      "role": "Backend Developer",
      "duration": "2022-2024",
      "achievements": ["Built microservices", "Improved performance 30%"]
    }
  ],
  "education": [
    {"institution": "University XYZ", "degree": "BSc CS", "year": 2022}
  ],
  "suggested_positions": [
    "Java Backend Developer",
    "Full Stack Developer",
    "Software Engineer"
  ],
  "knowledge_gaps": [
    "Cloud Computing",
    "System Design"
  ]
}
'
WHERE feature_code IN ('SCAN_CV_UPLOAD', 'SCAN_CV_TEXT')
  AND system_prompt IS NULL;

UPDATE ai_feature_config
SET system_prompt = 'Extract the technical skills required by the following job description (JD).

Return a JSON object with exactly one field:
{
  "skills": ["Java", "Spring Boot", "MySQL", "REST API"]
}

Rules:
- Only hard/technical skills (languages, frameworks, databases, tools, platforms).
- No soft skills, no responsibilities, no years of experience.
- Use short canonical names, e.g. "Spring Boot", "PostgreSQL", "AWS", "CI/CD".
- At most 20 items, no duplicates.
'
WHERE feature_code = 'EXTRACT_JD_SKILLS'
  AND system_prompt IS NULL;

-- ---------------------------------------------------------------------------
-- 6. Seed giá mẫu — GIÁ TẠM, admin sẽ chỉnh.
--    Token cho gpt-4o-mini: 150 µc/token input, 600 µc/token output.
--    Fixed 1 credit/lần (1_000_000 µc) cho mỗi feature, provider nội bộ.
-- ---------------------------------------------------------------------------
INSERT INTO ai_price (provider, model, unit, price_micro_per_unit, effective_from, created_at)
VALUES
    ('openai', 'gpt-4o-mini', 'TEXT_INPUT',  150, '2026-01-01 00:00:00', NOW(6)),
    ('openai', 'gpt-4o-mini', 'TEXT_OUTPUT', 600, '2026-01-01 00:00:00', NOW(6))
ON DUPLICATE KEY UPDATE price_micro_per_unit = VALUES(price_micro_per_unit);

INSERT INTO ai_price (provider, model, unit, price_micro_per_unit, effective_from, created_at)
VALUES
    ('internal', 'SCAN_CV_UPLOAD',           'FIXED_REQUEST', 1000000, '2026-01-01 00:00:00', NOW(6)),
    ('internal', 'SCAN_CV_TEXT',             'FIXED_REQUEST', 1000000, '2026-01-01 00:00:00', NOW(6)),
    ('internal', 'EXTRACT_JD_SKILLS',        'FIXED_REQUEST', 1000000, '2026-01-01 00:00:00', NOW(6)),
    ('internal', 'STUDY_GENERATE_QUESTIONS', 'FIXED_REQUEST', 1000000, '2026-01-01 00:00:00', NOW(6)),
    ('internal', 'STUDY_EVAL_ANSWER',        'FIXED_REQUEST', 1000000, '2026-01-01 00:00:00', NOW(6)),
    ('internal', 'AI_INTERVIEW_QUESTION',    'FIXED_REQUEST', 1000000, '2026-01-01 00:00:00', NOW(6)),
    ('internal', 'AI_INTERVIEW_EVALUATE',    'FIXED_REQUEST', 1000000, '2026-01-01 00:00:00', NOW(6)),
    ('internal', 'AI_INTERVIEW_TRANSCRIBE',  'FIXED_REQUEST', 1000000, '2026-01-01 00:00:00', NOW(6))
ON DUPLICATE KEY UPDATE price_micro_per_unit = VALUES(price_micro_per_unit);
