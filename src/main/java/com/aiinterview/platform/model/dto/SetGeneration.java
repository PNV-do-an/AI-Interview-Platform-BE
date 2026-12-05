package com.aiinterview.platform.model.dto;

import java.util.List;

/**
 * Kết quả thô của một lần AI sinh bộ: {@code theme} và {@code concept} nằm ở root, từng câu
 * mang {@code archetype} (spec §6.1). Chưa phải entity — việc dựng {@code Question}/
 * {@code QuestionSet} (content_key, fingerprint, subtopic) nằm ở QuestionSetService.
 */
public record SetGeneration(String theme, String concept, List<GeneratedQuestion> questions) {

    /**
     * Một câu AI trả về. {@code archetype}/{@code difficulty} giữ nguyên chuỗi thô để tầng dựng
     * entity tự hạ về giá trị mặc định khi AI trả nhãn lạ (spec §6).
     */
    public record GeneratedQuestion(
            String questionText,
            String correctAnswer,
            String explanation,
            String options,
            String archetype,
            String difficulty) {
    }
}
