package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.enums.QuestionArchetype;
import com.aiinterview.platform.model.enums.QuestionReviewStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** Một câu trong bộ ở màn hậu kiểm (spec 2026-11-24 §7.7). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminQuestionResponse {

    private Long id;
    private String questionText;
    /** JSON gốc của cột {@code question.options} — admin UI tự parse. */
    private String options;
    private String correctAnswer;
    private String explanation;
    private QuestionArchetype archetype;
    private QuestionReviewStatus reviewStatus;
    private Boolean aiGenerated;
    private String source;
    private LocalDateTime createdAt;
}
