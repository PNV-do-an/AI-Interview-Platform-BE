package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionSetScope;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.model.enums.SubtopicSource;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Một bộ ở màn hậu kiểm (spec 2026-11-24 §7.7).
 * Ở danh sách, {@code questions} và {@code duplicateWarnings} để null; chi tiết mới có.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminQuestionSetResponse {

    private Long id;
    private String setName;
    private QuestionSetScope scope;
    private String skillKey;
    private String skillName;
    private DifficultyLevel difficulty;
    private QuestionType questionType;
    private String language;
    private String theme;
    private Long subtopicId;
    private String subtopicKey;
    private String subtopicName;
    private SubtopicSource subtopicSource;
    private Integer timesUsed;
    private long questionCount;
    private long rejectedCount;
    private LocalDateTime createdAt;

    private List<AdminQuestionResponse> questions;
    private List<QuestionDuplicateResponse> duplicateWarnings;
}
