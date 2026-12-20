package com.aiinterview.platform.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class CvTextRequest {

    @NotBlank(message = "CV text is required")
    @Size(max = 30000, message = "CV text must not exceed 30000 characters")
    private String cvText;

    /** Vị trí đích chọn trước khi parse; bỏ trống được (client cũ). */
    private Long targetPositionId;
}
