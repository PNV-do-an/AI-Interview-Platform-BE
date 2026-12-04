package com.aiinterview.platform.model.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class GeneratedCvSaveRequest {

    @NotBlank(message = "templateId không được để trống")
    @Size(max = 50)
    private String templateId;

    @Size(max = 255)
    private String title;

    @NotNull(message = "Dữ liệu CV không được để trống")
    @Valid
    private CvBuilderData data;
}
