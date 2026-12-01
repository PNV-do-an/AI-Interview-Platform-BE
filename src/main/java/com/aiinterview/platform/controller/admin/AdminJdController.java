package com.aiinterview.platform.controller.admin;

import com.aiinterview.platform.common.response.ApiResponse;
import com.aiinterview.platform.model.dto.request.AdminJdRequest;
import com.aiinterview.platform.model.dto.response.AdminJdResponse;
import com.aiinterview.platform.service.admin.AdminJdService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * STAFF tự nhập JD kèm hai bộ kỹ năng. Rule URL cho {@code /api/v1/admin/jds/**} là ADMIN/STAFF,
 * annotation ở đây là lớp thứ hai; STAFF đăng được ngay, không qua vòng duyệt.
 */
@RestController
@RequestMapping("/api/v1/admin/jds")
@PreAuthorize("hasAnyRole('STAFF','ADMIN')")
@RequiredArgsConstructor
public class AdminJdController {

    private final AdminJdService adminJdService;

    /** POST /api/v1/admin/jds — tạo JD mới, mặc định status OPEN. */
    @PostMapping
    public ResponseEntity<ApiResponse<AdminJdResponse>> createJd(
            @Valid @RequestBody AdminJdRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                "Đã tạo JD", adminJdService.create(request)));
    }

    /** PUT /api/v1/admin/jds/{id} — sửa JD và ghi đè hai bộ kỹ năng. */
    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<AdminJdResponse>> updateJd(
            @PathVariable Long id,
            @Valid @RequestBody AdminJdRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                "Đã cập nhật JD", adminJdService.update(id, request)));
    }
}
