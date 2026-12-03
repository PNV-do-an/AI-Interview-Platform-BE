package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionType;

import java.util.List;

/**
 * Chọn câu trong một cell (spec 2026-11-24 §7.3). Tách khỏi {@link QuestionBankService} để
 * phần "đọc + sắp ưu tiên + lọc câu đã làm" kiểm thử được mà không cần AI.
 *
 * <p>Hybrid: ưu tiên lấy đủ câu từ **một** bộ (giữ theme + mạch tăng dần), chỉ bù từ bộ kế tiếp
 * khi bộ đó thiếu câu — nhờ vậy `served` vẫn bằng `requested` dù bộ có câu bị REJECTED.</p>
 */
public interface QuestionSetRotationService {

    /**
     * Chọn tối đa {@code needed} câu cho cell, theo thứ tự bộ ưu tiên:
     * chưa nhận → {@code available_at} cũ nhất → ít dùng nhất → id.
     * Câu đã có trong {@code study_answer} của user bị loại.
     */
    Selection select(String skillKey, DifficultyLevel difficulty, QuestionType type,
                     String language, int needed, Long userId);

    /** Số bộ còn hiệu dụng của cell (bộ có ít nhất một câu chưa REJECTED). */
    long usableSetCount(String skillKey, DifficultyLevel difficulty, QuestionType type, String language);

    /**
     * Id các bộ của cell theo đúng thứ tự ưu tiên của {@link #select} — dùng cho màn "user chọn bộ"
     * để danh sách hiển thị cùng thứ tự với bộ mà hệ thống sẽ cấp.
     */
    List<Long> prioritizedSetIds(String skillKey, DifficultyLevel difficulty, QuestionType type,
                                 String language, Long userId);

    /**
     * Ghi dấu đã cấp: tăng {@code use_count}, đặt {@code last_used_at = now},
     * {@code available_at = null} (đang làm dở). Chỉ tính lại cooldown khi topic hoàn thành (§4.7).
     */
    void markServed(Long userId, List<Long> setIds);

    /** Câu đã chọn và các bộ đã đóng góp câu (dùng để ghi usage). */
    record Selection(List<Question> questions, List<Long> setIds) {

        public Selection {
            questions = questions == null ? List.of() : List.copyOf(questions);
            setIds = setIds == null ? List.of() : List.copyOf(setIds);
        }

        public static Selection empty() {
            return new Selection(List.of(), List.of());
        }
    }
}
