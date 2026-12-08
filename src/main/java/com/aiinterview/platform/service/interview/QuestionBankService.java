package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.model.entity.QuestionSet;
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
     * Lấy tối đa {@code needed} câu hỏi cho một cell (skill + độ khó + loại + ngôn ngữ).
     *
     * <p>Câu có sẵn trong cell được cấp trước (ưu tiên một bộ, bù từ bộ khác khi thiếu);
     * chỉ sinh bộ mới khi cell còn chỗ và vẫn thiếu câu (spec 2026-11-24 §7.2, §7.3).
     * Câu trả về là bản copy chưa có id, {@code poolQuestionId} trỏ về câu gốc.</p>
     *
     * @param position chỉ để giữ chữ ký cho interview — bộ câu hỏi không gắn position (D14)
     */
    AcquireResult acquire(String position, String skillTag, DifficultyLevel difficulty,
                          QuestionType type, String language, int needed, Long userId);

    /** Lấy câu như {@link #acquire}, đồng thời truyền focus gap skill cho lần AI top-up. */
    default AcquireResult acquireWithFocus(String position, String skillTag, DifficultyLevel difficulty,
                                           QuestionType type, String language, int needed,
                                           String focus, Long userId) {
        return acquire(position, skillTag, difficulty, type, language, needed, userId);
    }

    /**
     * Cấp **toàn bộ** câu của một bộ user đã chọn (luồng study — màn chọn bộ): không cắt theo {@code questionsPerTopic},
     * không bù từ bộ khác và không gọi AI.
     *
     * <p>Câu chưa trả lời được ưu tiên; nếu cả bộ đã trả lời hết thì cấp lại từ đầu (học lại).
     * Bộ không thuộc đúng cell của skill/độ khó đang chọn thì trả 400.</p>
     */
    AcquireResult acquireFromStudy(String position, String skillTag, DifficultyLevel difficulty,
                                 QuestionType type, String language, Long setId, Long userId);

    /**
     * Gom câu nền cho phỏng vấn từ **một bộ** của cell (skill + độ khó + essay + ngôn ngữ).
     *
     * <p>Ưu tiên bộ {@code scope = INTERVIEW}; cell chưa có thì dùng bộ {@code STUDY} (không sinh trùng
     * khi chưa cần). Cell trống hoàn toàn mới sinh một bộ {@code INTERVIEW} rồi cấp lại. Không cắt theo
     * {@code needed} — cắt theo quota archetype do {@code InterviewQuestionPlanner} quyết ở caller.
     * Không ghi {@code user_set_usage}: cooldown xoay vòng chỉ thuộc luồng study.</p>
     */
    InterviewAcquisition acquireForInterview(String skillTag, DifficultyLevel difficulty,
                                             String language, int needed);

    /**
     * Sinh một bộ mới theo yêu cầu của user (form "tạo bộ câu hỏi") rồi persist.
     *
     * <p>{@code subtopicKey} null thì AI tự chọn nhãn trong taxonomy của skill; {@code focus} null
     * thì AI tự chọn theme. Trần {@code max-sets-per-cell} và quota {@code sets-per-subtopic}
     * vẫn áp dụng như luồng tự động.</p>
     */
    QuestionSet createSetForUser(String position, String skillTag, DifficultyLevel difficulty,
                                 QuestionType type, String language, int targetSize,
                                 String subtopicKey, String focus, Long userId);
}
