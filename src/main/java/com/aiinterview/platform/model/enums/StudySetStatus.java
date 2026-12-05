package com.aiinterview.platform.model.enums;

/**
 * Trạng thái học của **một user** với một bộ câu hỏi (suy ra từ số câu đã trả lời).
 *
 * <p>Dùng cho màn "user chọn bộ": bộ đã làm hết vẫn hiện để user chọn làm lại.</p>
 */
public enum StudySetStatus {

    /** Chưa trả lời câu nào. */
    NOT_STARTED,

    /** Đã làm một phần, còn câu chưa trả lời. */
    IN_PROGRESS,

    /** Đã trả lời đủ số câu dùng được — chọn lại là học lại từ đầu. */
    COMPLETED
}