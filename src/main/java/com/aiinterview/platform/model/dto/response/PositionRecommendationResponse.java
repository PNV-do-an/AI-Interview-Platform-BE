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
public class PositionRecommendationResponse {

    private Long positionId;
    private String title;
    private String slug;
    private String level;
    private String description;

    /** Cấp bậc người dùng chọn trong hồ sơ ({@code user_cv.target_level}); null khi chưa chọn. */
    private String targetLevel;

    /**
     * Số bậc vị trí cao hơn cấp bậc mục tiêu: dương = cần lên level, 0 = đúng tầm, âm = thấp hơn;
     * null khi thiếu nhãn nên không so sánh được.
     */
    private Integer levelGap;

    private int requiredSkillCount;
    private int matchedSkillCount;
    private int matchPercentage;

    @Builder.Default
    private List<String> matchedSkills = new ArrayList<>();

    @Builder.Default
    private List<String> missingSkills = new ArrayList<>();
}
