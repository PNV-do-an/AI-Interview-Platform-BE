package com.aiinterview.platform.controller.admin;

import com.aiinterview.platform.common.response.ApiResponse;
import com.aiinterview.platform.model.dto.request.SettingsLogoRequest;
import com.aiinterview.platform.model.dto.response.AdminSettingsResponse;
import com.aiinterview.platform.model.dto.response.AiHealthResponse;
import com.aiinterview.platform.model.dto.response.SettingsLogoResponse;
import com.aiinterview.platform.service.admin.AdminSettingsService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Platform settings (spec 007). A raw map body on PUT so unknown keys can be rejected
 * with a per-key 422 instead of being silently dropped by a typed DTO.
 */
@RestController
@RequestMapping("/api/v1/admin/settings")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminSettingsController {

    private final AdminSettingsService adminSettingsService;

    /** GET /api/v1/admin/settings */
    @GetMapping
    public ResponseEntity<ApiResponse<AdminSettingsResponse>> getSettings() {
        return ResponseEntity.ok(ApiResponse.success(adminSettingsService.getSettings()));
    }

    /** PUT /api/v1/admin/settings — grouped object; invalid values ⇒ 422, nothing written. */
    @PutMapping
    public ResponseEntity<ApiResponse<AdminSettingsResponse>> updateSettings(
            @RequestBody Map<String, Object> body) {
        return ResponseEntity.ok(ApiResponse.success("Đã lưu cấu hình",
                adminSettingsService.updateSettings(body)));
    }

    /** GET /api/v1/admin/settings/logo — logo tách khỏi payload settings chính. */
    @GetMapping("/logo")
    public ResponseEntity<ApiResponse<SettingsLogoResponse>> getLogo() {
        return ResponseEntity.ok(ApiResponse.success(adminSettingsService.getLogo()));
    }

    /** PUT /api/v1/admin/settings/logo — nhận data URL PNG/JPG/WEBP/SVG ≤ 2MB. */
    @PutMapping("/logo")
    public ResponseEntity<ApiResponse<SettingsLogoResponse>> updateLogo(
            @Valid @RequestBody SettingsLogoRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Đã cập nhật logo",
                adminSettingsService.updateLogo(request.getLogoUrl())));
    }

    /** DELETE /api/v1/admin/settings/logo — quay về logo mặc định của giao diện. */
    @DeleteMapping("/logo")
    public ResponseEntity<ApiResponse<Void>> deleteLogo() {
        adminSettingsService.deleteLogo();
        return ResponseEntity.ok(ApiResponse.success("Đã xóa logo", null));
    }

    /** GET /api/v1/admin/settings/ai-health — số liệu thật 24h + pool DB hiện tại. */
    @GetMapping("/ai-health")
    public ResponseEntity<ApiResponse<AiHealthResponse>> getAiHealth() {
        return ResponseEntity.ok(ApiResponse.success(adminSettingsService.getAiHealth()));
    }
}
