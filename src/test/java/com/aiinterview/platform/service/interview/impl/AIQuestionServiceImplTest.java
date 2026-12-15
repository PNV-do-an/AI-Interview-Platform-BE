package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.model.dto.response.AnswerEvaluationResponse;
import com.aiinterview.platform.service.ai.credit.AiExecutionTemplate;
import com.aiinterview.platform.service.ai.credit.AiFeatureHandler;
import com.aiinterview.platform.service.ai.credit.model.AiExecutionResult;
import com.aiinterview.platform.service.infra.OpenAiClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Chấm câu trả lời theo rubric 4 tiêu chí (spec 2026-11-24 §13.4). Điểm quan trọng là server
 * cộng điểm từ breakdown chứ không tin con số tổng AI tự khai, và cờ is_correct phải khớp điểm.
 *
 * <p>Lời gọi AI đi qua {@link AiExecutionTemplate} (mock) nên test không gọi mạng; phần luồng
 * set/mock interview còn dùng {@link OpenAiClient} trực tiếp nên vẫn được mock.</p>
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class AIQuestionServiceImplTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private AiExecutionTemplate aiExecutionTemplate;
    private OpenAiClient openAiClient;
    private AIQuestionServiceImpl service;

    @BeforeEach
    void setUp() {
        aiExecutionTemplate = mock(AiExecutionTemplate.class);
        openAiClient = mock(OpenAiClient.class);
        service = new AIQuestionServiceImpl(aiExecutionTemplate, openAiClient, objectMapper, mock(com.aiinterview.platform.rubric.RubricService.class));
    }

    @Test
    void sumsCriterionScoresInsteadOfTrustingTheSelfReportedTotal() throws Exception {
        // Arrange: rubric cho 8 điểm nhưng AI tự khai score = 3.0
        givenEvaluationJson("""
                {
                  "criteria": [
                    {"name": "core_definition", "score": 3, "max_score": 3, "comment": "defined redis"},
                    {"name": "answers_the_question", "score": 3, "max_score": 3, "comment": "on topic"},
                    {"name": "key_points_covered", "score": 1, "max_score": 2, "comment": "missing persistence"},
                    {"name": "depth", "score": 1, "max_score": 2, "comment": "one example"}
                  ],
                  "score": 3.0,
                  "is_correct": false,
                  "feedback": "Thiếu ý về persistence.",
                  "model_answer": "Reference answer"
                }
                """);

        // Act
        AnswerEvaluationResponse result = service.evaluateAnswer("What is Redis?", "In-memory store", null, "Fast store");

        // Assert: điểm là tổng tiêu chí, cờ is_correct suy từ tổng đó
        assertThat(result.getScore()).isEqualTo(8.0);
        assertThat(result.getIsCorrect()).isTrue();
        assertThat(result.getCriteria()).hasSize(4);
        assertThat(result.getCriteria().get(2).getMaxScore()).isEqualTo(2.0);
    }

    @Test
    void marksTheAnswerIncorrectWhenTheCriteriaTotalStaysBelowSix() throws Exception {
        // Arrange: tổng tiêu chí = 4 dù AI khai is_correct = true
        givenEvaluationJson("""
                {
                  "criteria": [
                    {"name": "core_definition", "score": 2, "max_score": 3, "comment": "partial"},
                    {"name": "answers_the_question", "score": 1, "max_score": 3, "comment": "off topic"},
                    {"name": "key_points_covered", "score": 1, "max_score": 2, "comment": "missing"},
                    {"name": "depth", "score": 0, "max_score": 2, "comment": "none"}
                  ],
                  "score": 4.0,
                  "is_correct": true,
                  "feedback": "Chưa đúng trọng tâm.",
                  "model_answer": "Reference answer"
                }
                """);

        // Act
        AnswerEvaluationResponse result = service.evaluateAnswer("What is Redis?", "In-memory store", null, "A database");

        // Assert: dưới ngưỡng 6 là chưa đạt, không phụ thuộc cờ AI tự khai
        assertThat(result.getScore()).isEqualTo(4.0);
        assertThat(result.getIsCorrect()).isFalse();
    }

    @Test
    void fallsBackToTheSelfReportedScoreWhenTheRubricIsMissing() throws Exception {
        // Arrange: AI bỏ breakdown (model cũ hoặc trả thiếu), chỉ còn score + is_correct
        givenEvaluationJson("""
                {
                  "score": 7.5,
                  "is_correct": true,
                  "feedback": "Ổn.",
                  "model_answer": "Reference answer"
                }
                """);

        // Act
        AnswerEvaluationResponse result = service.evaluateAnswer("What is Redis?", "In-memory store", null, "Fast store");

        // Assert: không có breakdown thì giữ nguyên hành vi cũ thay vì trả 0 điểm
        assertThat(result.getScore()).isEqualTo(7.5);
        assertThat(result.getIsCorrect()).isTrue();
        assertThat(result.getCriteria()).isEmpty();
    }

    /**
     * Mock khung AI cho feature STUDY_EVAL_ANSWER: trả JSON cố định bọc trong kết quả credit,
     * đúng đường đi thật sau khi lời gọi chấm điểm được chuyển sang {@link AiExecutionTemplate}.
     */
    private void givenEvaluationJson(String json) throws Exception {
        when(aiExecutionTemplate.<JsonNode>execute(eq("STUDY_EVAL_ANSWER"), anyString(), isNull(), isNull(),
                any(AiFeatureHandler.class)))
                .thenReturn(AiExecutionResult.<JsonNode>builder()
                        .value(objectMapper.readTree(json))
                        .build());
    }
}
