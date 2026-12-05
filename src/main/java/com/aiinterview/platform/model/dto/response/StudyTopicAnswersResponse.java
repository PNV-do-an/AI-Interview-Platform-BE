package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.enums.DifficultyLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/** Một topic trong {@code GET /api/v1/study/programs/{id}/answers} (spec §13.3). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudyTopicAnswersResponse {

    private Long topicId;

    private String title;

    private String skillName;

    private DifficultyLevel difficulty;

    private String setName;

    private String theme;

    @Builder.Default
    private List<StudyQuestionAnswerResponse> questions = new ArrayList<>();
}
