package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.model.entity.Question;

import java.util.List;

/**
 * Kết quả gom câu nền cho một buổi phỏng vấn (một cell của JD).
 *
 * <p>Khác {@link AcquireResult} của study: đây là **câu gốc trong bank** (còn id, còn set),
 * không phải bản copy gắn topic — buổi phỏng vấn không lưu câu vào bảng riêng.</p>
 *
 * <p>{@code served} có thể nhỏ hơn {@code requested} khi cell không đủ câu; caller phải
 * chấp nhận buổi ngắn hơn thay vì tự bịa thêm.</p>
 */
public record InterviewAcquisition(List<Question> questions, int requested, List<Long> setIds) {

    public InterviewAcquisition {
        questions = questions == null ? List.of() : List.copyOf(questions);
        setIds = setIds == null ? List.of() : List.copyOf(setIds);
    }

    public int served() {
        return questions.size();
    }

    public static InterviewAcquisition empty(int requested) {
        return new InterviewAcquisition(List.of(), requested, List.of());
    }
}
