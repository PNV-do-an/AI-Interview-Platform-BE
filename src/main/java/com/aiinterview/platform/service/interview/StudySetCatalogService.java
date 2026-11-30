package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.model.dto.request.CreateQuestionSetRequest;
import com.aiinterview.platform.model.dto.response.StudyQuestionSetResponse;
import com.aiinterview.platform.model.dto.response.StudySubtopicResponse;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionType;

import java.util.List;

/**
 * Màn "user chọn bộ": liệt kê subtopic/bộ của một cell, và tạo bộ mới theo form.
 *
 * <p>Khác {@link QuestionBankService}: lớp này chỉ đọc danh sách cho user xem, còn việc cấp câu
 * cho topic vẫn do {@code acquire}/{@code acquireFromStudy} quyết định.</p>
 */
public interface StudySetCatalogService {

    /** Subtopic đang dùng của skill — dữ liệu cho ô chọn subtopic trong form tạo bộ. */
    List<StudySubtopicResponse> listSubtopics(String skillName);

    /**
     * Bộ của cell (skill + độ khó + loại + ngôn ngữ) kèm trạng thái học của user, sắp theo đúng
     * thứ tự ưu tiên của rotation. Trả cả bộ đã làm hết để user chọn làm lại.
     */
    List<StudyQuestionSetResponse> listSets(Long userId, String skillName, DifficultyLevel difficulty,
                                            QuestionType type, String language);

    /** Tạo bộ mới từ form — chỉ chỗ này mới gọi AI trong luồng chọn bộ. */
    StudyQuestionSetResponse createSet(Long userId, CreateQuestionSetRequest request);
}