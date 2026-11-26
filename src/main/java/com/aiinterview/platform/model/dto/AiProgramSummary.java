package com.aiinterview.platform.model.dto;

import java.util.List;

/**
 * Nhận xét tổng do AI sinh cho một program (spec 2026-11-24 §13.5).
 *
 * <p>Đây là thứ được cache vào {@code study_program.ai_summary} dưới dạng JSON; thời điểm sinh
 * nằm ở cột {@code ai_summary_at} nên record không giữ {@code generatedAt}.</p>
 */
public record AiProgramSummary(String level, List<String> strengths, List<String> gaps,
                               List<NextStep> nextSteps) {

    public AiProgramSummary {
        strengths = strengths == null ? List.of() : List.copyOf(strengths);
        gaps = gaps == null ? List.of() : List.copyOf(gaps);
        nextSteps = nextSteps == null ? List.of() : List.copyOf(nextSteps);
    }

    /** Bước tiếp theo trỏ về skill/subtopic cụ thể để nối với taxonomy (§7.9). */
    public record NextStep(String skillName, String subtopicKey, String reason) {
    }
}
