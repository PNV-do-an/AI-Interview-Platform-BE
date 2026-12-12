package com.aiinterview.platform.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class SubtopicSuggestionRequest {

    @NotBlank(message = "skillKey không được để trống")
    @Size(max = 100, message = "skillKey tối đa 100 ký tự")
    private String skillKey;

    @Size(max = 8, message = "language tối đa 8 ký tự")
    private String language;
}
