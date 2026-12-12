package com.aiinterview.platform.model.dto.request;

import com.aiinterview.platform.model.enums.QuestionArchetype;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

@Data
public class AdminQuestionUpdateRequest {

    @NotBlank(message = "questionText không được để trống")
    private String questionText;

    private String correctAnswer;
    private String explanation;
    private QuestionArchetype archetype;
    private List<String> options;
}
