package com.aiinterview.platform.model.dto.request;

import com.aiinterview.platform.model.enums.QuestionArchetype;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

/** Admin thêm câu thủ công vào bộ có sẵn (spec 2026-11-24 §7.4). */
@Data
public class AdminQuestionCreateRequest {

    @NotBlank(message = "questionText không được để trống")
    private String questionText;

    private String correctAnswer;

    private String explanation;

    /** Bỏ trống thì BE gán DEFINITION để diversity vẫn đếm được. */
    private QuestionArchetype archetype;

    /** Chỉ dùng cho câu MCQ; BE serialize thành cột {@code question.options} (json). */
    private List<String> options;
}
