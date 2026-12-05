package com.aiinterview.platform.controller.admin;

import com.aiinterview.platform.common.response.ApiResponse;
import com.aiinterview.platform.model.dto.request.AdminQuestionCreateRequest;
import com.aiinterview.platform.model.dto.request.AdminQuestionSetCreateRequest;
import com.aiinterview.platform.model.dto.request.ReviewStatusUpdateRequest;
import com.aiinterview.platform.model.dto.response.AdminQuestionResponse;
import com.aiinterview.platform.model.dto.response.AdminQuestionSetResponse;
import com.aiinterview.platform.model.dto.response.QuestionDuplicateResponse;
import com.aiinterview.platform.model.dto.response.SubtopicCoverageResponse;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionSetScope;
import com.aiinterview.platform.service.admin.QuestionSetAdminService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Hậu kiểm ngân hàng câu hỏi (spec 2026-11-24 §7.1, §7.4, §7.7).
 * Toàn bộ route yêu cầu role ADMIN.
 */
@RestController
@RequestMapping("/api/v1/admin/question-sets")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class QuestionSetAdminController {

    private final QuestionSetAdminService questionSetAdminService;

    /** GET /api/v1/admin/question-sets?skillKey=docker&difficulty=&scope=&page=0&size=20 */
    @GetMapping
    public ResponseEntity<ApiResponse<Page<AdminQuestionSetResponse>>> getSets(
            @RequestParam(required = false) String skillKey,
            @RequestParam(required = false) DifficultyLevel difficulty,
            @RequestParam(required = false) QuestionSetScope scope,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.max(1, Math.min(size, 100));
        return ResponseEntity.ok(ApiResponse.success(questionSetAdminService.getSets(
                skillKey, difficulty, scope, PageRequest.of(Math.max(0, page), safeSize))));
    }

    /** GET /api/v1/admin/question-sets/duplicates?skillKey=docker — cảnh báo trùng chéo (§7.7) */
    @GetMapping("/duplicates")
    public ResponseEntity<ApiResponse<List<QuestionDuplicateResponse>>> getDuplicates(
            @RequestParam String skillKey) {
        return ResponseEntity.ok(ApiResponse.success(questionSetAdminService.findDuplicates(skillKey)));
    }

    /** GET /api/v1/admin/question-sets/coverage?skillKey=docker — bảng coverage theo subtopic (§7.9) */
    @GetMapping("/coverage")
    public ResponseEntity<ApiResponse<SubtopicCoverageResponse>> getCoverage(
            @RequestParam String skillKey) {
        return ResponseEntity.ok(ApiResponse.success(questionSetAdminService.getCoverage(skillKey)));
    }

    /** GET /api/v1/admin/question-sets/{id} — câu trong bộ + cảnh báo trùng */
    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<AdminQuestionSetResponse>> getSet(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(questionSetAdminService.getSet(id)));
    }

    /** POST /api/v1/admin/question-sets — sinh bộ trước cho một cell (§7.1) */
    @PostMapping
    public ResponseEntity<ApiResponse<AdminQuestionSetResponse>> createSet(
            @Valid @RequestBody AdminQuestionSetCreateRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Đã tạo bộ câu hỏi",
                questionSetAdminService.createSet(request)));
    }

    /** POST /api/v1/admin/question-sets/{id}/questions — thêm câu thủ công (§7.4) */
    @PostMapping("/{id}/questions")
    public ResponseEntity<ApiResponse<AdminQuestionResponse>> addQuestion(
            @PathVariable Long id,
            @Valid @RequestBody AdminQuestionCreateRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Đã thêm câu hỏi vào bộ",
                questionSetAdminService.addQuestion(id, request)));
    }

    /** PATCH /api/v1/admin/question-sets/{id}/questions/{qid} — duyệt / từ chối (§7.7) */
    @PatchMapping("/{id}/questions/{qid}")
    public ResponseEntity<ApiResponse<AdminQuestionResponse>> updateReviewStatus(
            @PathVariable Long id,
            @PathVariable Long qid,
            @Valid @RequestBody ReviewStatusUpdateRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Đã cập nhật trạng thái duyệt",
                questionSetAdminService.updateQuestionReviewStatus(id, qid, request.getReviewStatus())));
    }
}
