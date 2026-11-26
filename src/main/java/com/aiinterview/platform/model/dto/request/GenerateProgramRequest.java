package com.aiinterview.platform.model.dto.request;

import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.ProgramType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class GenerateProgramRequest {

    private ProgramType programType;

    private String targetPosition;

    private Integer questionsPerTopic;

    /**
     * Skill + level do user chọn từ {@code GET /study/skill-options} (spec §7.10).
     * Bắt buộc: không còn đường tự động suy từ CV.
     */
    @Valid
    @Size(max = 5, message = "Chỉ chọn tối đa 5 kỹ năng")
    private List<SkillSelection> skills;

    @Data
    public static class SkillSelection {

        @NotBlank(message = "Tên kỹ năng không được để trống")
        private String skillName;

        @NotNull(message = "Phải chọn độ khó cho từng kỹ năng")
        private DifficultyLevel difficulty;
    }
}
