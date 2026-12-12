package com.aiinterview.platform.controller.settings;

import com.aiinterview.platform.common.response.ApiResponse;
import com.aiinterview.platform.model.dto.response.PublicSettingsResponse;
import com.aiinterview.platform.service.admin.AdminSettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public branding/localization settings (no auth). Used by FE to apply
 * default language/timezone and system logo without admin privileges.
 */
@RestController
@RequestMapping("/api/v1/settings")
@RequiredArgsConstructor
public class PublicSettingsController {

    private final AdminSettingsService adminSettingsService;

    @GetMapping("/public")
    public ResponseEntity<ApiResponse<PublicSettingsResponse>> getPublicSettings() {
        return ResponseEntity.ok(ApiResponse.success(adminSettingsService.getPublicSettings()));
    }
}
