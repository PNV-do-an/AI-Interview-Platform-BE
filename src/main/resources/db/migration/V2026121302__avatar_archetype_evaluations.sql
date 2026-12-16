-- Additive metadata: historical reports and evaluations are never recomputed.
ALTER TABLE interview_session_questions ADD COLUMN archetype VARCHAR(32) NULL,
    ADD COLUMN source_question_id BIGINT NULL;
ALTER TABLE interview_answers ADD COLUMN evaluation_json TEXT NULL;
ALTER TABLE interview_report
    MODIFY COLUMN chuyen_mon INT NULL,
    MODIFY COLUMN du_an INT NULL,
    MODIFY COLUMN tu_duy INT NULL,
    MODIFY COLUMN truyen_dat INT NULL,
    MODIFY COLUMN muc_khop INT NULL,
    MODIFY COLUMN overall_score INT NULL,
    ADD COLUMN source VARCHAR(255) NULL,
    ADD COLUMN status VARCHAR(255) NULL,
    ADD COLUMN evaluations_json TEXT NULL;
