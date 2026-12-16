-- Align question type columns with the only values supported by QuestionType.
-- Existing environments may still have the older enum, which does not yet
-- accept ESSAY. Widen first, map legacy free-form/code/audio prompts, then
-- narrow to the values supported by the current application. Preserve nullability.
ALTER TABLE question
    MODIFY COLUMN question_type ENUM('MCQ', 'ESSAY', 'SHORT_ANSWER', 'CODE', 'AUDIO') NOT NULL;

ALTER TABLE ai_question_cache
    MODIFY COLUMN question_type ENUM('MCQ', 'ESSAY', 'SHORT_ANSWER', 'CODE', 'AUDIO') NULL;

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
