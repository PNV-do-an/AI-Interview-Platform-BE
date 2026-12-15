package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.enums.QuestionArchetype;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Một câu trong study log. Câu chưa trả lời vẫn xuất hiện với
 * {@code userAnswer}/{@code score} null (spec §13.3).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudyQuestionAnswerResponse {

    private Long questionId;

    private String questionText;

    private QuestionArchetype archetype;

    private String userAnswer;

    private Double score;

    private Boolean isCorrect;

    private String rubricArchetype;
    private Long rubricRevision;
    private String classification;
    @Builder.Default
    private List<AnswerEvaluationResponse.Criterion> criteria = new ArrayList<>();
    private String feedback;

    private String modelAnswer;

    @Builder.Default
    private List<String> strengths = new ArrayList<>();

    @Builder.Default
    private List<String> improvements = new ArrayList<>();

    private Integer attemptCount;

    private LocalDateTime submittedAt;
}
