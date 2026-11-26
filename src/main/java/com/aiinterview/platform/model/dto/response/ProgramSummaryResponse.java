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
 * {@code GET /api/v1/study/programs/{id}/summary} — số liệu local + nhận xét AI (spec §13.3).
 *
 * <p>{@code stats} luôn tính từ DB nên không bao giờ lệch; {@code aiSummary} chỉ là lớp diễn giải
 * và bị cache theo {@code ai_summary_at} (§13.6).</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProgramSummaryResponse {

    private Long programId;

    private Stats stats;

    /** null khi chưa đủ dữ liệu để gọi AI (dưới 3 câu) hoặc AI lỗi — xem {@code message}. */
    private AiSummary aiSummary;

    private String message;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Stats {

        private Integer totalQuestions;

        private Integer answered;

        private Double avgScore;

        @Builder.Default
        private List<SkillStat> bySkill = new ArrayList<>();

        @Builder.Default
        private List<ArchetypeStat> byArchetype = new ArrayList<>();
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SkillStat {

        private String skillName;

        private Long answered;

        private Double avgScore;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ArchetypeStat {

        private QuestionArchetype archetype;

        private Long answered;

        private Double avgScore;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AiSummary {

        private String level;

        @Builder.Default
        private List<String> strengths = new ArrayList<>();

        @Builder.Default
        private List<String> gaps = new ArrayList<>();

        @Builder.Default
        private List<NextStep> nextSteps = new ArrayList<>();

        private LocalDateTime generatedAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NextStep {

        private String skillName;

        private String subtopicKey;

        private String reason;
    }
}
