package com.aiinterview.platform.controller.admin;

import com.aiinterview.platform.common.response.ApiResponse;
import com.aiinterview.platform.model.dto.request.SubtopicMergeRequest;
import com.aiinterview.platform.model.dto.request.SubtopicRenameRequest;
import com.aiinterview.platform.model.dto.request.SubtopicUpdateRequest;
import com.aiinterview.platform.model.dto.response.SkillSubtopicResponse;
import com.aiinterview.platform.service.admin.QuestionSetAdminService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Quản lý taxonomy subtopic (spec 2026-11-24 §7.9).
 * {@code subtopic_key} là identity nên không có route đổi key — chỉ đổi tên, promote, gộp.
 */
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class SkillSubtopicAdminController {

    private final QuestionSetAdminService questionSetAdminService;

    /** PUT /api/v1/admin/skills/{skillKey}/subtopics — khai báo taxonomy do admin quản lý */
    @PutMapping("/skills/{skillKey}/subtopics")
    public ResponseEntity<ApiResponse<List<SkillSubtopicResponse>>> saveSubtopics(
            @PathVariable String skillKey,
            @Valid @RequestBody SubtopicUpdateRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Đã cập nhật subtopic",
                questionSetAdminService.saveSubtopics(skillKey, request.getSubtopics())));
    }

    /** PATCH /api/v1/admin/subtopics/{id} — đổi tên hiển thị */
    @PatchMapping("/subtopics/{id}")
    public ResponseEntity<ApiResponse<SkillSubtopicResponse>> renameSubtopic(
            @PathVariable Long id,
            @Valid @RequestBody SubtopicRenameRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Đã đổi tên subtopic",
                questionSetAdminService.renameSubtopic(id, request.getName())));
    }

    /** POST /api/v1/admin/subtopics/{id}/promote — AI_SUGGESTED → ADMIN */
    @PostMapping("/subtopics/{id}/promote")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<SkillSubtopicResponse>> promoteSubtopic(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success("Đã promote subtopic",
                questionSetAdminService.promoteSubtopic(id)));
    }

    /** POST /api/v1/admin/subtopics/{id}/merge — gộp nhãn AI về subtopic chính thức */
    @PostMapping("/subtopics/{id}/merge")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<SkillSubtopicResponse>> mergeSubtopic(
            @PathVariable Long id,
            @Valid @RequestBody SubtopicMergeRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Đã gộp subtopic",
                questionSetAdminService.mergeSubtopic(id, request.getTargetId())));
    }
}
