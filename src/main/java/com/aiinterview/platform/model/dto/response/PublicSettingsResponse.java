package com.aiinterview.platform.model.dto.response;

import lombok.Builder;
import lombok.Data;

/**
 * Public system settings exposed to all clients (no auth required).
 * Contains only non-sensitive branding/localization values.
 */
@Data
@Builder
public class PublicSettingsResponse {
    private String platformName;
    private String defaultLanguage;
    private String timezone;
    /** data URL hoặc null khi dùng logo mặc định. */
    private String logoUrl;
}
