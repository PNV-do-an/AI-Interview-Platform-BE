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

    /** Các gap skill/subtopic user muốn AI ưu tiên khi sinh bộ mới. */
    @Size(max = 20, message = "Chỉ được truyền tối đa 20 gap skill")
    private List<String> gapSkills;

    /**
     * Skill + level do user chọn từ {@code GET /study/skill-options} (spec §7.10).
     * Bắt buộc: không còn đường tự động suy từ CV.
     */
    @Valid
    @Size(min = 1, max = 1, message = "Mỗi lần chỉ được chọn đúng 1 chủ đề")
    private List<SkillSelection> skills;

    @Data
    public static class SkillSelection {

        @NotBlank(message = "Tên kỹ năng không được để trống")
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
