-- Align question type columns with the only values supported by QuestionType.
-- Live data check (2026-12-15): question has 160 ESSAY rows and no other values;
-- ai_question_cache is empty. Do not map legacy values to ESSAY without evidence.
-- Preserve each table's existing nullability.

ALTER TABLE question
    MODIFY COLUMN question_type ENUM('MCQ', 'ESSAY') NOT NULL;

ALTER TABLE ai_question_cache
    MODIFY COLUMN question_type ENUM('MCQ', 'ESSAY') NULL;
