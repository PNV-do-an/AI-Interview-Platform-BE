package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.common.exception.AIServiceException;
import com.aiinterview.platform.model.dto.response.AnswerEvaluationResponse;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.service.interview.AIQuestionService;
import com.aiinterview.platform.common.AiCreditHeaders;
import com.aiinterview.platform.service.ai.credit.AiExecutionTemplate;
import com.aiinterview.platform.service.ai.credit.DelegatingAiFeatureHandler;
import com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest;
import com.aiinterview.platform.service.ai.credit.model.AiExecutionResult;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class AIQuestionServiceImpl implements AIQuestionService {

    private final AiExecutionTemplate aiExecutionTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public List<Question> generateQuestions(String position, String skill,
                                            Map<DifficultyLevel, Integer> distribution,
                                            QuestionType type, int count) {
        if (skill == null || skill.isBlank()) {
            throw new AIServiceException("Skill trống, không thể generate câu hỏi");
        }
        List<Question> questions = new ArrayList<>();
        int allocated = 0;

        List<Map.Entry<DifficultyLevel, Integer>> active = distribution.entrySet().stream()
                .filter(e -> e.getValue() != null && e.getValue() > 0)
                .toList();
        if (active.isEmpty()) {
            throw new AIServiceException("Difficulty distribution rỗng, không thể generate câu hỏi");
        }

        List<Integer> neededList = new ArrayList<>();
        int sumNeeded = 0;
        for (Map.Entry<DifficultyLevel, Integer> entry : active) {
            int percent = entry.getValue();
            int needed = (int) Math.round(count * percent / 100.0);
            neededList.add(needed);
            sumNeeded += needed;
        }
        int leftover = count - sumNeeded;
        int spread = 0;
        while (leftover > 0) {
            neededList.set(spread % neededList.size(), neededList.get(spread % neededList.size()) + 1);
            spread++;
            leftover--;
        }

        for (int i = 0; i < active.size(); i++) {
            DifficultyLevel difficulty = active.get(i).getKey();
            int needed = neededList.get(i);
            if (needed <= 0) {
                continue;
            }

            String prompt = buildQuestionPrompt(position, skill, difficulty, type, needed);
            JsonNode root = executeJson("STUDY_GENERATE_QUESTIONS", prompt);
            JsonNode arr = root.path("questions");
            if (!arr.isArray()) {
                throw new AIServiceException("AI trả dữ liệu không hợp lệ: thiếu field 'questions'");
            }
            for (JsonNode item : arr) {
                if (allocated >= count) {
                    break;
                }
                try {
                    Question q = parseQuestion(item, position, skill, difficulty, type);
                    questions.add(q);
                    allocated++;
                } catch (Exception e) {
                    log.warn("Bỏ qua câu hỏi không hợp lệ từ AI: {}", e.getMessage());
                }
            }
        }

        if (questions.isEmpty()) {
            throw new AIServiceException("Không generate được câu hỏi nào");
        }
        return questions;
    }

    @Override
    public AnswerEvaluationResponse evaluateAnswer(String questionText, String expectedAnswer,
                                                   String questionExplanation, String userAnswer) {
        String prompt = buildEvaluationPrompt(questionText, expectedAnswer, userAnswer);
        JsonNode node = executeJson("STUDY_EVAL_ANSWER", prompt);
        return mapEvaluation(node, expectedAnswer, questionExplanation);
    }

    private JsonNode executeJson(String featureCode, String prompt) {
        AiExecutionResult<JsonNode> result = aiExecutionTemplate.execute(featureCode, prompt,
                AiCreditHeaders.currentRequestId(), AiCreditHeaders.currentIdempotencyKey(),
                new DelegatingAiFeatureHandler<>(featureCode,
                        (input, retry) -> AiCompletionRequest.builder()
                                .userPrompt(String.valueOf(input) + (retry == null ? "" : "\n\nPrevious validation error: " + retry))
                                .responseFormat("json_object").build(),
                        this::parseJson));
        return result.getValue();
    }

    private JsonNode parseJson(AiResponse response) {
        try {
            return objectMapper.readTree(response.getContent());
        } catch (Exception e) {
            throw new AIServiceException("AI trả về JSON không hợp lệ", e);
        }
    }

    @Override
    public String buildCacheKey(String position, String skill, DifficultyLevel difficulty, String questionText) {
        String base = (position == null ? "" : position) + "|"
                + (skill == null ? "" : skill) + "|"
                + (difficulty == null ? "" : difficulty) + "|"
                + (questionText == null ? "" : questionText);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(base.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private Question parseQuestion(JsonNode item, String position, String skill,
                                   DifficultyLevel difficulty, QuestionType type) {
        String questionText = item.path("question_text").asText().trim();
        if (questionText.isEmpty()) {
            throw new IllegalArgumentException("Câu hỏi trống");
        }

        return Question.builder()
                .skillTag(item.hasNonNull("skill_tag") ? item.path("skill_tag").asText().trim() : skill)
                .difficulty(parseDifficulty(item.path("difficulty").asText(), difficulty))
                .questionType(type)
                .questionText(questionText)
                .options(serializeOptions(item, type))
                .correctAnswer(item.path("correct_answer").isMissingNode() ? null : item.path("correct_answer").asText())
                .explanation(item.path("explanation").isMissingNode() ? null : item.path("explanation").asText())
                .aiGenerated(true)
                .source("AI")
                .cacheKey(buildCacheKey(position, skill, difficulty, questionText))
                .timesUsed(0)
                .build();
    }

    private String serializeOptions(JsonNode item, QuestionType type) {
        JsonNode options = item.path("options");
        if (!options.isArray() || options.isEmpty() || type != QuestionType.MCQ) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(options);
        } catch (Exception e) {
            log.warn("Không serialize được options: {}", e.getMessage());
            return null;
        }
    }

    private DifficultyLevel parseDifficulty(String raw, DifficultyLevel fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return DifficultyLevel.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private AnswerEvaluationResponse mapEvaluation(JsonNode node, String modelAnswer, String explanation) {
        double score = node.path("score").isNumber() ? node.path("score").asDouble() : 0.0;

        Boolean isCorrect = null;
        if (node.path("is_correct").isBoolean()) {
            isCorrect = node.path("is_correct").asBoolean();
        } else if (node.path("is_correct").isNumber()) {
            isCorrect = node.path("is_correct").asInt() != 0;
        }

        return AnswerEvaluationResponse.builder()
                .score(score)
                .isCorrect(isCorrect)
                .feedback(requiredText(node, "feedback"))
                .modelAnswer(modelAnswer)
                .explanation(explanation)
                .strengths(stringList(node.path("strengths")))
                .improvements(stringList(node.path("improvements")))
                .build();
    }

    private String requiredText(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? "" : value.asText();
    }

    private List<String> stringList(JsonNode node) {
        List<String> result = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                String text = item.asText().trim();
                if (!text.isEmpty()) {
                    result.add(text);
                }
            }
        }
        return result;
    }

    private String buildQuestionPrompt(String position, String skill,
                                       DifficultyLevel difficulty, QuestionType type, int count) {
        boolean mcq = type == QuestionType.MCQ;
        String optionsRule = mcq
                ? "- For MCQ questions: provide exactly 4 options as an array of objects "
                + "[{\"key\": \"A\", \"text\": \"Option text\"}, ...] and set \"correct_answer\" to the key (e.g. \"A\") of the correct option.\n"
                : "";
        String optionsField = mcq
                ? "\"options\": [{\"key\": \"A\", \"text\": \"Option A\"}, {\"key\": \"B\", \"text\": \"Option B\"}, {\"key\": \"C\", \"text\": \"Option C\"}, {\"key\": \"D\", \"text\": \"Option D\"}]\n"
                : "\"options\": null\n";
        return """
                Generate {{count}} interview questions for the position: "{{position}}", covering the skill: "{{skill}}".
                Question type: {{type}}. Difficulty: {{difficulty}}.

                Rules:
                - Each question must be practical and specific to the skill "{{skill}}".
                - The question must fit an interview for the position "{{position}}".
                - Answer in the same language as the question content.
                - Provide a concise correct answer and a short explanation.
                {{options_rule}}
                Return a JSON object with exactly this structure:
                {
                  "questions": [
                    {
                      "skill_tag": "example skill",
                      "difficulty": "{{difficulty}}",
                      "question_text": "Your question here",
                      "correct_answer": "Expected answer",
                      "explanation": "Why this answer is correct",
                      {{options_field}}
                    }
                  ]
                }

                STRICT: "questions" must be an array with exactly {{count}} items. No markdown, no extra text.
                """
                .replace("{{count}}", String.valueOf(count))
                .replace("{{position}}", position)
                .replace("{{skill}}", skill)
                .replace("{{type}}", type.name())
                .replace("{{difficulty}}", difficulty.name())
                .replace("{{options_rule}}", optionsRule)
                .replace("{{options_field}}", optionsField);
    }

    private String buildEvaluationPrompt(String questionText, String expectedAnswer, String userAnswer) {
        return """
                Evaluate the following study answer.
                IMPORTANT: Use the same language as the question and answers below.

                Question: {{question}}
                Expected Answer: {{expected}}
                User's Answer: {{answer}}

                Score the answer from 0 to 10 based on:
                1. Accuracy (correctness of the answer)
                2. Completeness (did they cover all aspects of the expected answer)
                3. Technical depth (understanding of concepts)

                Return a JSON object with exactly these fields:
                {
                  "score": 8.5,
                  "is_correct": true,
                  "feedback": "Clear, specific feedback in the same language as the answer",
                  "strengths": ["Strength 1", "Strength 2"],
                  "improvements": ["Improvement 1", "Improvement 2"]
                }

                STRICT: Only return this JSON object. No markdown, no extra text.
                """
                .replace("{{question}}", questionText == null ? "" : questionText)
                .replace("{{expected}}", expectedAnswer == null ? "" : expectedAnswer)
                .replace("{{answer}}", userAnswer == null ? "" : userAnswer);
    }
}
