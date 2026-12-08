package com.aiinterview.platform.service.admin;

import com.aiinterview.platform.model.dto.request.AdminQuestionCreateRequest;
import com.aiinterview.platform.model.dto.request.AdminQuestionSetCreateRequest;
import com.aiinterview.platform.model.dto.request.AdminQuestionSetUpdateRequest;
import com.aiinterview.platform.model.dto.request.AdminQuestionUpdateRequest;
import com.aiinterview.platform.model.dto.request.SubtopicUpdateRequest;
import com.aiinterview.platform.model.dto.response.AdminQuestionResponse;
import com.aiinterview.platform.model.dto.response.AdminQuestionSetResponse;
import com.aiinterview.platform.model.dto.response.QuestionDuplicateResponse;
import com.aiinterview.platform.model.dto.response.SkillSubtopicResponse;
import com.aiinterview.platform.model.dto.response.SubtopicCoverageResponse;
import com.aiinterview.platform.model.dto.response.SubtopicSuggestionResponse;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionReviewStatus;
import com.aiinterview.platform.model.enums.QuestionSetScope;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

/**
 * Hậu kiểm ngân hàng câu hỏi (spec 2026-11-24 §7.1, §7.4, §7.7, §7.9).
 *
 * <p>Mọi route đều nằm dưới {@code @PreAuthorize("hasRole('ADMIN')")} ở controller; service
 * không tự kiểm quyền.</p>
 */
public interface QuestionSetAdminService {

    /** §7.1 — sinh bộ trước cho một cell; gọi AI ngoài transaction. */
    AdminQuestionSetResponse createSet(AdminQuestionSetCreateRequest request);

    /** §7.4 — thêm câu thủ công; trùng {@code content_key} trong cell → 409. */
    AdminQuestionResponse addQuestion(Long setId, AdminQuestionCreateRequest request);

    /** §7.7 — danh sách bộ có lọc. */
    Page<AdminQuestionSetResponse> getSets(String skillKey, DifficultyLevel difficulty,
                                          QuestionSetScope scope, Pageable pageable);

    /** §7.7 — chi tiết bộ: câu + cảnh báo trùng chéo. */
    AdminQuestionSetResponse getSet(Long setId);

    AdminQuestionSetResponse updateSet(Long setId, AdminQuestionSetUpdateRequest request);

    void deleteSet(Long setId);

    AdminQuestionResponse updateQuestion(Long setId, Long questionId, AdminQuestionUpdateRequest request);

    /** §7.7 — duyệt / từ chối một câu. */
    AdminQuestionResponse updateQuestionReviewStatus(Long setId, Long questionId,
                                                     QuestionReviewStatus reviewStatus);

    /** §7.7 — cảnh báo trùng chéo của một skill. */
    List<QuestionDuplicateResponse> findDuplicates(String skillKey);

    /** §7.9 — bảng coverage: mỗi subtopic một dòng kèm số bộ, số câu, trạng thái. */
    SubtopicCoverageResponse getCoverage(String skillKey);

    /** §7.9 — upsert taxonomy subtopic do admin khai báo. */
    List<SkillSubtopicResponse> saveSubtopics(String skillKey, List<SubtopicUpdateRequest.Item> items);

    List<SubtopicSuggestionResponse> suggestSubtopics(String skillKey, String language);

    /** §7.9 — đổi tên hiển thị, giữ nguyên {@code subtopic_key}. */
    SkillSubtopicResponse renameSubtopic(Long id, String name);

    /** §7.9 — AI_SUGGESTED → ADMIN. */
    SkillSubtopicResponse promoteSubtopic(Long id);

    /** §7.9 — gộp nhãn: repoint {@code question_set.subtopic_id}, nguồn thành MERGED. */
    SkillSubtopicResponse mergeSubtopic(Long id, Long targetId);
}
