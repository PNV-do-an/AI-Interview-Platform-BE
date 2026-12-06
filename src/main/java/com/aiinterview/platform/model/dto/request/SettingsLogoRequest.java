package com.aiinterview.platform.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** PUT /api/v1/admin/settings/logo — data URL của ảnh logo. */
@Data
public class SettingsLogoRequest {

    @NotBlank(message = "Logo không được để trống")
    private String logoUrl;
}
