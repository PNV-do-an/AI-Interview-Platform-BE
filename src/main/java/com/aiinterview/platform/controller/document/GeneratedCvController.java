package com.aiinterview.platform.controller.document;

import com.aiinterview.platform.common.response.ApiResponse;
import com.aiinterview.platform.model.dto.request.GeneratedCvGenerateRequest;
import com.aiinterview.platform.model.dto.request.GeneratedCvSaveRequest;
import com.aiinterview.platform.model.dto.response.CvTemplateResponse;
import com.aiinterview.platform.model.dto.response.GeneratedCvResponse;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.repository.UserRepository;
import com.aiinterview.platform.security.utils.SecurityUtils;
import com.aiinterview.platform.service.document.GeneratedCvService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class GeneratedCvController {

    private final GeneratedCvService generatedCvService;
    private final UserRepository userRepository;

    /** GET /api/v1/cv/templates — danh sách template CV (public cho builder trước khi đăng nhập). */
    @GetMapping({"/api/v1/cv/templates", "/api/v1/generated-cvs/templates"})
    public ResponseEntity<ApiResponse<List<CvTemplateResponse>>> getTemplates() {
        return ResponseEntity.ok(ApiResponse.success(generatedCvService.getTemplates()));
    }

    /** POST /api/v1/generated-cvs — lưu CV builder có cấu trúc. */
    @PostMapping({"/api/v1/generated-cvs", "/api/v1/cv/documents"})
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<GeneratedCvResponse>> saveDraft(
            @Valid @RequestBody GeneratedCvSaveRequest request) {
        User candidate = SecurityUtils.getCurrentUser(userRepository);
        return ResponseEntity.ok(ApiResponse.success("Đã lưu CV",
                generatedCvService.saveDraft(candidate, request)));
    }

    /** PUT /api/v1/generated-cvs/{id} — cập nhật CV builder. */
    @PutMapping({"/api/v1/generated-cvs/{id}", "/api/v1/cv/documents/{id}"})
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<GeneratedCvResponse>> updateDraft(
            @PathVariable Long id,
            @Valid @RequestBody GeneratedCvSaveRequest request) {
        User candidate = SecurityUtils.getCurrentUser(userRepository);
        return ResponseEntity.ok(ApiResponse.success("Đã cập nhật CV",
                generatedCvService.updateDraft(candidate, id, request)));
    }

    /** POST /api/v1/generated-cvs/generate — tạo CV từ template */
    @PostMapping({"/api/v1/generated-cvs/generate", "/api/v1/cv/generate"})
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<GeneratedCvResponse>> generate(
            @Valid @RequestBody GeneratedCvGenerateRequest request) {
        User candidate = SecurityUtils.getCurrentUser(userRepository);
        return ResponseEntity.ok(ApiResponse.success(generatedCvService.generate(candidate, request)));
    }

    /** GET /api/v1/generated-cvs/my — CV đã tạo của user */
    @GetMapping("/api/v1/generated-cvs/my")
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<List<GeneratedCvResponse>>> getMyCvs() {
        User candidate = SecurityUtils.getCurrentUser(userRepository);
        return ResponseEntity.ok(ApiResponse.success(generatedCvService.getMyCvs(candidate)));
    }

    /** GET /api/v1/generated-cvs/{id} */
    @GetMapping("/api/v1/generated-cvs/{id}")
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<GeneratedCvResponse>> getCv(@PathVariable Long id) {
        User candidate = SecurityUtils.getCurrentUser(userRepository);
        return ResponseEntity.ok(ApiResponse.success(generatedCvService.getCv(candidate, id)));
    }

    /** PATCH /api/v1/generated-cvs/{id} — sửa nội dung */
    @PatchMapping("/api/v1/generated-cvs/{id}")
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<GeneratedCvResponse>> updateContent(
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        User candidate = SecurityUtils.getCurrentUser(userRepository);
        return ResponseEntity.ok(ApiResponse.success(
                generatedCvService.updateContent(candidate, id, body.get("content"))));
    }

    /** DELETE /api/v1/generated-cvs/{id} */
    @DeleteMapping("/api/v1/generated-cvs/{id}")
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        User candidate = SecurityUtils.getCurrentUser(userRepository);
        generatedCvService.delete(candidate, id);
        return ResponseEntity.ok(ApiResponse.success("Đã xóa CV đã tạo", null));
    }
}