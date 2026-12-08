-- Align server-side AI feature routing with the Gemini provider configured for this deployment.
-- The feature table is the runtime source of truth and previously retained OpenAI defaults.
UPDATE ai_feature_config
SET provider = 'gemini',
    model = CASE
        WHEN feature_code IN ('AI_INTERVIEW_EVALUATE', 'STUDY_EVAL_ANSWER')
            THEN 'gemini-3.5-flash'
        ELSE 'gemini-flash-lite-latest'
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE feature_code IN (
    'AI_INTERVIEW_EVALUATE',
    'AI_INTERVIEW_QUESTION',
    'AI_INTERVIEW_TRANSCRIBE',
    'EXTRACT_JD_SKILLS',
    'SCAN_CV_TEXT',
    'SCAN_CV_UPLOAD',
    'STUDY_EVAL_ANSWER',
    'STUDY_GENERATE_QUESTIONS'
);
