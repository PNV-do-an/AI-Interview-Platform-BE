package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionType;

/**
 * Ngân hàng câu hỏi dùng chung (bảng {@code question_set} + {@code question}), không phải cache.
 *
 * <p>Không có thành phần lưu trữ riêng: bộ thiếu thì sinh rồi ghi thẳng vào DB và trả cho
 * request hiện tại; lần sau đọc lại từ DB.</p>
 */
public interface QuestionBankService {

    /**
     * Lay toi da {@code needed} cau hoi cho mot cell (skill + do kho + loai + ngon ngu).
     *
     * <p>Cau co san trong cell duoc cap truoc (uu tien mot bo, bu tu bo khac khi thieu);
     * chi sinh bo moi khi cell con cho va van thieu cau (spec 2026-11-24 §7.2, §7.3).
     * Cau tra ve la ban copy chua co id, {@code poolQuestionId} tro ve cau goc.</p>
     *
     * @param position chi de giu chu ky cho interview — bo cau hoi khong gan position (D14)
     */
    AcquireResult acquire(String position, String skillTag, DifficultyLevel difficulty,
                          QuestionType type, String language, int needed, Long userId);
}
