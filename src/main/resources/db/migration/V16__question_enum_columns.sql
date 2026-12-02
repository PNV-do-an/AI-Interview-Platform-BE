-- Entity Question/QuestionSet dùng @Enumerated(EnumType.STRING) nhưng baseline V13 tạo
-- các cột này là varchar(20); Hibernate 6.4 với ddl-auto=validate từ chối khởi động
-- (Schema-validation: found varchar, expecting enum). Chuyển sang ENUM đúng tập giá trị
-- của QuestionArchetype / DifficultyLevel / QuestionType để app boot được trên DB mới.
ALTER TABLE `question`
    MODIFY COLUMN `archetype` ENUM('DEFINITION', 'COMPARISON', 'APPLICATION', 'DEBUGGING', 'TRADE_OFF', 'SCENARIO')
        COLLATE utf8mb4_unicode_ci DEFAULT NULL,
    MODIFY COLUMN `review_status` ENUM('AUTO_APPROVED', 'APPROVED', 'REJECTED')
        COLLATE utf8mb4_unicode_ci NOT NULL;

ALTER TABLE `question_set`
    MODIFY COLUMN `scope` ENUM('STUDY', 'INTERVIEW')
        COLLATE utf8mb4_unicode_ci NOT NULL,
    MODIFY COLUMN `difficulty` ENUM('BEGINNER', 'INTERMEDIATE', 'ADVANCED', 'MIXED')
        COLLATE utf8mb4_unicode_ci NOT NULL,
    MODIFY COLUMN `question_type` ENUM('MCQ', 'SHORT_ANSWER', 'CODE', 'AUDIO')
        COLLATE utf8mb4_unicode_ci NOT NULL;

ALTER TABLE `skill_subtopic`
    MODIFY COLUMN `source` ENUM('ADMIN', 'AI_SUGGESTED')
        COLLATE utf8mb4_unicode_ci NOT NULL,
    MODIFY COLUMN `status` ENUM('ACTIVE', 'MERGED')
        COLLATE utf8mb4_unicode_ci NOT NULL;
