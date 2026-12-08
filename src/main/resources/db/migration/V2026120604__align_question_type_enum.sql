-- Align the legacy study question enum with the current Java QuestionType enum.
-- The application supports only MCQ and ESSAY; legacy free-text/code/audio values
-- are preserved as essay questions before narrowing the enum.
UPDATE question
SET question_type = 'ESSAY'
WHERE question_type IN ('SHORT_ANSWER', 'CODE', 'AUDIO');

UPDATE ai_question_cache
SET question_type = 'ESSAY'
WHERE question_type IN ('SHORT_ANSWER', 'CODE', 'AUDIO');

ALTER TABLE question
    MODIFY COLUMN question_type ENUM('MCQ', 'ESSAY') NOT NULL;

ALTER TABLE ai_question_cache
    MODIFY COLUMN question_type ENUM('MCQ', 'ESSAY') NULL;
