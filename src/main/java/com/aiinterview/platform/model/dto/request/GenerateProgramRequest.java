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

    @Size(max = 200, message = "Vị trí mục tiêu tối đa 200 ký tự")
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
        @Size(max = 200, message = "Tên kỹ năng tối đa 200 ký tự")
        private String skillName;

        @NotNull(message = "Phải chọn độ khó cho từng kỹ năng")
        private DifficultyLevel difficulty;

        /**
         * Bộ user chọn ở màn {@code GET /study/question-sets}. Null = để hệ thống tự chọn bộ
         * theo rotation như trước; có giá trị thì cấp đúng bộ đó và không gọi AI
         * (bộ đã làm hết thì học lại từ đầu).
         */
        private Long setId;
    }
}
