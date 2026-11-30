package com.aiinterview.platform.model.dto;

import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import com.aiinterview.platform.model.enums.QuestionSetScope;
import com.aiinterview.platform.model.enums.QuestionType;

import java.util.List;
import java.util.Map;

/**
 * Đầu vào của một lần sinh bộ câu hỏi (spec 2026-11-24 §6, §7.3.1).
 *
 * <p>{@code constraintConcepts} khác rỗng khi skill đã có subtopic do admin khai báo:
 * AI buộc chọn một nhãn trong danh sách đó, không được tự đặt nhãn mới. Rỗng nghĩa là
 * skill chưa có taxonomy nên AI tự đề xuất "concept".</p>
 *
 * <p>{@code requestedSubtopicKey} và {@code requestedTheme} chỉ có giá trị khi **user tự tạo bộ**
 * qua form: lúc đó subtopic và chủ đề do user quyết, AI không được tự đổi.</p>
 */
public record SetGenerationContext(
        String skillKey,
        String skillName,
        DifficultyLevel difficulty,
        QuestionType type,
        String language,
        QuestionSetScope scope,
        int targetSize,
        List<String> constraintConcepts,
        List<String> existingConcepts,
        List<String> existingThemes,
        List<String> existingTexts,
        Map<QuestionArchetype, Integer> archetypeQuota,
        // Subtopic user chọn sẵn; null nghĩa là để AI tự chọn nhãn như luồng topUp.
        String requestedSubtopicKey,
        // Chủ đề user yêu cầu; null nghĩa là để AI tự chọn theme.
        String requestedTheme) {

    /** Giữ chữ ký cũ cho các caller không có yêu cầu riêng của user. */
    public SetGenerationContext(String skillKey, String skillName, DifficultyLevel difficulty,
                                QuestionType type, String language, QuestionSetScope scope,
                                int targetSize, List<String> constraintConcepts,
                                List<String> existingConcepts, List<String> existingThemes,
                                List<String> existingTexts,
                                Map<QuestionArchetype, Integer> archetypeQuota) {
        this(skillKey, skillName, difficulty, type, language, scope, targetSize, constraintConcepts,
                existingConcepts, existingThemes, existingTexts, archetypeQuota, null, null);
    }

    public SetGenerationContext {
        // Prompt dựng chuỗi trực tiếp từ các list này; null sẽ làm mất cả khối trong prompt.
        constraintConcepts = constraintConcepts == null ? List.of() : List.copyOf(constraintConcepts);
        existingConcepts = existingConcepts == null ? List.of() : List.copyOf(existingConcepts);
        existingThemes = existingThemes == null ? List.of() : List.copyOf(existingThemes);
        existingTexts = existingTexts == null ? List.of() : List.copyOf(existingTexts);
        archetypeQuota = archetypeQuota == null ? Map.of() : Map.copyOf(archetypeQuota);
    }

    /** Bản sao có ràng buộc nhãn — dùng sau khi đã lọc subtopic admin còn chỗ trống. */
    public SetGenerationContext withConstraintConcepts(List<String> concepts) {
        return new SetGenerationContext(skillKey, skillName, difficulty, type, language, scope,
                targetSize, concepts, existingConcepts, existingThemes, existingTexts, archetypeQuota,
                requestedSubtopicKey, requestedTheme);
    }
}
