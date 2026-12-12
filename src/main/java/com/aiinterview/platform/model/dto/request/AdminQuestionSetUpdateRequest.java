package com.aiinterview.platform.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AdminQuestionSetUpdateRequest {

    @NotBlank(message = "setName không được để trống")
    @Size(max = 120, message = "setName tối đa 120 ký tự")
    private String setName;

    @NotBlank(message = "theme không được để trống")
    @Size(max = 255, message = "theme tối đa 255 ký tự")
    private String theme;
}
