package com.aiinterview.platform.controller.interview;

import com.aiinterview.platform.common.response.ApiResponse;
import com.aiinterview.platform.model.dto.request.CreateQuestionSetRequest;
import com.aiinterview.platform.model.dto.response.StudyQuestionSetResponse;
import com.aiinterview.platform.model.dto.response.StudySubtopicResponse;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.service.auth.UserService;
import com.aiinterview.platform.service.interview.StudySetCatalogService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Màn "user chọn bộ" (spec 2026-11-24 §7.3 bổ sung): user tự xem bộ của một cell, chọn bộ để làm
 * hoặc tự tạo bộ mới. Không có chỗ nào ở đây trả câu hỏi — cấp câu vẫn đi qua
 * {@code POST /study/generate} với {@code setId}.
 */
@RestController
@RequestMapping("/api/v1/study")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class StudySetController {

    private final StudySetCatalogService studySetCatalogService;
    private final UserService userService;

    /** GET /api/v1/study/subtopics — subtopic đang dùng của skill, cho ô chọn trong form tạo bộ. */
    @GetMapping("/subtopics")
    public ResponseEntity<ApiResponse<List<StudySubtopicResponse>>> getSubtopics(
            @RequestParam String skillName) {
        return ResponseEntity.ok(ApiResponse.success(studySetCatalogService.listSubtopics(skillName)));
    }

    /**
     * GET /api/v1/study/question-sets — bộ của cell kèm trạng thái học của user.
     * Sắp theo đúng thứ tự rotation nên bộ đầu tiên là bộ hệ thống sẽ cấp nếu user không chọn.
     */
    @GetMapping("/question-sets")
    public ResponseEntity<ApiResponse<List<StudyQuestionSetResponse>>> getQuestionSets(
            @RequestParam String skillName,
            @RequestParam DifficultyLevel difficulty,
            @RequestParam(defaultValue = "ESSAY") QuestionType type,
            @RequestParam(required = false) String language,
            Authentication authentication) {
        User user = currentUser(authentication);
        return ResponseEntity.ok(ApiResponse.success(studySetCatalogService.listSets(
                user.getId(), skillName, difficulty, type, language)));
    }

    /** POST /api/v1/study/question-sets — tạo bộ mới theo form; đây là chỗ duy nhất tốn một lần gọi AI. */
    @PostMapping("/question-sets")
    public ResponseEntity<ApiResponse<StudyQuestionSetResponse>> createQuestionSet(
            @Valid @RequestBody CreateQuestionSetRequest request,
            Authentication authentication) {
        User user = currentUser(authentication);
        return ResponseEntity.ok(ApiResponse.success("Tạo bộ câu hỏi thành công",
                studySetCatalogService.createSet(user.getId(), request)));
    }

    private User currentUser(Authentication authentication) {
        return userService.findByEmail(authentication.getName());
    }
}