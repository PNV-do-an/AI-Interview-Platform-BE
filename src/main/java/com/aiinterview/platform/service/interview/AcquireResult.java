package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.model.entity.Question;

import java.util.List;

/**
 * Kết quả một lần lấy câu cho một cell (spec 2026-11-24 §7.2, §7.3).
 *
 * <p>{@code questions} là **bản copy** (chưa có id, {@code poolQuestionId} trỏ về câu gốc):
 * caller gắn {@code topic} rồi save, câu gốc trong bank vẫn tái sử dụng được. Vì vậy
 * {@code served} có thể nhỏ hơn {@code requested} khi cell đã đạt trần và không còn câu phù hợp.</p>
 *
 * <p>{@code setId} là bộ nguồn chính (bộ cấp nhiều câu nhất được chọn trước); null khi
 * không cấp được câu nào.</p>
 */
public record AcquireResult(List<Question> questions, int requested, Long setId) {

    public AcquireResult {
        questions = questions == null ? List.of() : List.copyOf(questions);
    }

    /** Số câu thực sự cấp được — luôn bằng kích thước danh sách, không nhận từ ngoài. */
    public int served() {
        return questions.size();
    }

    public static AcquireResult empty(int requested) {
        return new AcquireResult(List.of(), requested, null);
    }
}
