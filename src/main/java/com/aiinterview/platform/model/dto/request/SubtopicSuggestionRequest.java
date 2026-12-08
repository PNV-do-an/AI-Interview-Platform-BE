package com.aiinterview.platform.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class SubtopicSuggestionRequest {

    @NotBlank(message = "skillKey không được để trống")
    @Size(max = 120, message = "skillKey tối đa 120 ký tự")
    private String skillKey;

    @Size(max = 20, message = "language tối đa 20 ký tự")
    private String language;
}
