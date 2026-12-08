package com.aiinterview.platform.model.dto.request;

import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionSetScope;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** Admin tạo trước một bộ câu hỏi (spec 2026-11-24 §7.1). */
@Data
public class AdminQuestionSetCreateRequest {

    @NotNull(message = "scope không được để trống")
    private QuestionSetScope scope;

    @NotBlank(message = "skillName không được để trống")
    private String skillName;

    @NotNull(message = "difficulty không được để trống")
    private DifficultyLevel difficulty;

    @NotNull(message = "questionType không được để trống")
    private QuestionType questionType;

    /** Mặc định "en" nếu bỏ trống. */
    private String language;

    /** Mặc định {@code study.question-set.target-size} nếu bỏ trống. */
    @Min(value = 1, message = "targetSize phải >= 1")
    @Max(value = 50, message = "targetSize phải <= 50")
    private Integer targetSize;

    /** Bỏ trống thì AI chọn subtopic theo quy tắc §7.3.1. */
    private String subtopicKey;

    /** Tên bộ admin muốn đặt trước; trùng thì BE tự lùi số thứ tự (§4.6). */
    @Size(max = 5, message = "setNames tối đa 5 giá trị")
    private List<String> setNames;

    /** Các dạng câu muốn ưu tiên trong bộ; bỏ trống thì dùng quota mặc định của hệ thống. */
    @Size(max = 6, message = "archetypes tối đa 6 giá trị")
    private List<QuestionArchetype> archetypes;
}
