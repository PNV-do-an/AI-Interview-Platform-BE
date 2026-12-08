package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.model.enums.StudySetStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Một bộ câu hỏi của cell, kèm trạng thái học **của riêng user** — dữ liệu cho màn "user chọn bộ".
 *
 * <p>Bộ là tài sản dùng chung (không có user_id); phần riêng của user nằm ở
 * {@code answeredCount}/{@code status}/{@code availableAt}.</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudyQuestionSetResponse {

    private Long setId;

    private String setName;

    private String theme;

    /** Alias rõ nghĩa cho FE: chủ đề/bối cảnh của bộ câu hỏi. */
    private String topic;

    private String subtopicKey;

    private String subtopicName;

    private DifficultyLevel difficulty;

    private QuestionType questionType;

    private String language;

    /** Số câu dùng được (đã loại câu REJECTED). */
    private int totalQuestions;

    /** Số câu user đã trả lời trong bộ này. */
    private int answeredCount;

    private StudySetStatus status;

    /** Còn câu chưa trả lời — chỉ những bộ này mới nên hiện ở tab "chưa làm". */
    private int remainingQuestions;

    private LocalDateTime lastUsedAt;

    /** Cooldown: trước thời điểm này bộ vẫn được xếp sau các bộ khác. */
    private LocalDateTime availableAt;
}
