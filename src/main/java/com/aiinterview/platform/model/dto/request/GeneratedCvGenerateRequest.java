package com.aiinterview.platform.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class GeneratedCvGenerateRequest {

    @NotBlank
    private String templateId;

    private Long cvId;

    private Long jobId;

    private String title;
}