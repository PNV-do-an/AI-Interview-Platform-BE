package com.aiinterview.platform.model.dto.response;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Logo hệ thống (spec 007 mở rộng). Logo nằm ở endpoint riêng để GET /admin/settings
 * không phải tải chuỗi base64 nhiều MB mỗi lần mở trang.
 */
@Data
@Builder
public class SettingsLogoResponse {

    /** Data URL `data:image/...;base64,...`; null khi chưa cấu hình. */
    private String logoUrl;
    private LocalDateTime updatedAt;
    private String updatedBy;
}
