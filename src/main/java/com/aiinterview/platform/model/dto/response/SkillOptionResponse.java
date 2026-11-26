package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.enums.DifficultyLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Một dòng skill user có thể chọn để luyện tập (spec 2026-11-24 §7.10). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SkillOptionResponse {

    private String skillName;

    private String skillKey;

    /** 0–100, suy từ proficiency + số năm trong CV; chỉ để FE sắp thứ tự, không gọi AI. */
    private Integer matchScore;

    /** 3 dòng đầu danh sách là gợi ý mặc định. */
    private Boolean recommended;

    /** User sửa được trước khi gọi /study/generate. */
    private DifficultyLevel suggestedDifficulty;
}
