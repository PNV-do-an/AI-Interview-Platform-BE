package com.aiinterview.platform.controller.admin;

import com.aiinterview.platform.common.response.ApiResponse;
import com.aiinterview.platform.model.dto.request.CvTemplateRequest;
import com.aiinterview.platform.model.dto.response.CvTemplateResponse;
import com.aiinterview.platform.service.admin.AdminCvTemplateService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/cv-templates")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminCvTemplateController {

    private final AdminCvTemplateService adminCvTemplateService;

    /** GET /api/v1/admin/cv-templates?search=&active= */
    @GetMapping
    public ResponseEntity<ApiResponse<List<CvTemplateResponse>>> list(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Boolean active) {
        return ResponseEntity.ok(ApiResponse.success(adminCvTemplateService.list(search, active)));
    }

    /** GET /api/v1/admin/cv-templates/{id} */
    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<CvTemplateResponse>> get(@PathVariable String id) {
        return ResponseEntity.ok(ApiResponse.success(adminCvTemplateService.get(id)));
    }

    /** POST /api/v1/admin/cv-templates */
    @PostMapping
    public ResponseEntity<ApiResponse<CvTemplateResponse>> create(
            @Valid @RequestBody CvTemplateRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Đã tạo template CV",
                adminCvTemplateService.create(request)));
    }

    /** PUT /api/v1/admin/cv-templates/{id} — mã template bất biến. */
    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<CvTemplateResponse>> update(
            @PathVariable String id,
            @Valid @RequestBody CvTemplateRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Đã cập nhật template CV",
                adminCvTemplateService.update(id, request)));
    }

    /** PATCH /api/v1/admin/cv-templates/{id}/status?active=false */
    @PatchMapping("/{id}/status")
    public ResponseEntity<ApiResponse<CvTemplateResponse>> changeStatus(
            @PathVariable String id,
            @RequestParam boolean active) {
        return ResponseEntity.ok(ApiResponse.success(
                active ? "Đã bật template CV" : "Đã tắt template CV",
                adminCvTemplateService.changeStatus(id, active)));
    }

    /** DELETE /api/v1/admin/cv-templates/{id} — chặn nếu đang có CV dùng. */
    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable String id) {
        adminCvTemplateService.delete(id);
        return ResponseEntity.ok(ApiResponse.success("Đã xóa template CV", null));
    }
}
