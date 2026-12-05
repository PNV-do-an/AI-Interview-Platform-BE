package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.InterviewStyle;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * Câu nền cho một buổi phỏng vấn, gom từ bank theo JD.
 *
 * <p>{@code served} có thể nhỏ hơn {@code requested} khi cell của một skill chưa đủ câu; FE phải
 * chấp nhận buổi ngắn hơn thay vì giả định đủ câu.</p>
 */
@Data
@Builder
public class InterviewSeedPlanResponse {

    private Long jobId;
    private String jobTitle;
    private String position;
    private InterviewStyle style;
    private DifficultyLevel difficulty;
    private int requested;
    private int served;
    private List<Seed> questions;

    @Data
    @Builder
    public static class Seed {

        private String skillName;
        private String skillKey;
        private String questionText;
        private QuestionArchetype archetype;

        /** Id câu gốc trong bank — để trace lại, không phải id câu của phiên. */
        private Long questionId;

        private Long setId;
    }
}
