package com.aiinterview.platform.model.enums;

import java.util.EnumMap;
import java.util.Map;

/**
 * Phong cách hỏi của một buổi phỏng vấn — chỉ đổi tỉ lệ archetype lúc cắt câu,
 * không đổi cell của bộ câu hỏi (bộ vẫn khoá theo skill + độ khó).
 *
 * <p>Trọng số ở đây là tỉ lệ tương đối; số câu thực tế do
 * {@code InterviewQuestionPlanner.archetypeQuota} chia theo tổng số câu của buổi.</p>
 */
public enum InterviewStyle {

    /** Cân bằng như quota mặc định của một bộ (spec 2026-11-24 §6.2). */
    BALANCED,

    /** Thiên lý thuyết: định nghĩa, so sánh, đánh đổi. */
    TECHNICAL,

    /** Thiên xử lý vấn đề: áp dụng, tìm lỗi, tình huống mở. */
    PROBLEM_SOLVING;

    /** Trọng số archetype của style — luôn giữ thứ tự khai báo enum để kết quả tất định. */
    public Map<QuestionArchetype, Integer> archetypeWeights() {
        Map<QuestionArchetype, Integer> weights = new EnumMap<>(QuestionArchetype.class);
        switch (this) {
            case TECHNICAL -> {
                weights.put(QuestionArchetype.DEFINITION, 3);
                weights.put(QuestionArchetype.COMPARISON, 2);
                weights.put(QuestionArchetype.TRADE_OFF, 1);
                weights.put(QuestionArchetype.APPLICATION, 1);
            }
            case PROBLEM_SOLVING -> {
                weights.put(QuestionArchetype.APPLICATION, 2);
                weights.put(QuestionArchetype.DEBUGGING, 2);
                weights.put(QuestionArchetype.SCENARIO, 2);
                weights.put(QuestionArchetype.DEFINITION, 1);
            }
            case BALANCED -> {
                weights.put(QuestionArchetype.DEFINITION, 2);
                weights.put(QuestionArchetype.COMPARISON, 2);
                weights.put(QuestionArchetype.APPLICATION, 2);
                weights.put(QuestionArchetype.DEBUGGING, 1);
                weights.put(QuestionArchetype.TRADE_OFF, 1);
                weights.put(QuestionArchetype.SCENARIO, 2);
            }
        }
        return weights;
    }
}
