package com.aiinterview.platform.model.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AnswerEvaluationResponse {

    private String rubricArchetype;
    private Long rubricRevision;
    private String rubricSnapshot;
    private String classification;
    private Double score;
    private Boolean isCorrect;
    private String feedback;
    private String modelAnswer;
    private String explanation;

    @Builder.Default
    private List<String> strengths = new ArrayList<>();

    @Builder.Default
    private List<String> improvements = new ArrayList<>();

    // Điểm theo từng tiêu chí của rubric: FE hiển thị được cấu trúc câu trả lời
    // (định nghĩa / đúng trọng tâm / đủ ý / chiều sâu) thay vì một con số tổng.
    @Builder.Default
    private List<Criterion> criteria = new ArrayList<>();

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Criterion {
        private String criterionId;
        private Double weight;
        private Double contribution;
        private String name;
        private Double score;
        private Double maxScore;
        private String comment;
    }
}