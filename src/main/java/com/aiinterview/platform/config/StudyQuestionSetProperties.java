package com.aiinterview.platform.config;

import com.aiinterview.platform.model.enums.QuestionArchetype;
import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;

/**
 * Cấu hình ngân hàng câu hỏi (spec 2026-11-24 §8).
 *
 * <p>Dùng {@code @Value} thay vì {@code @ConfigurationProperties}: harness offline chỉ có
 * spring-context/spring-data (không có spring-boot), và quota là map khoá enum nên bind từng
 * khoá là cách tường minh nhất.</p>
 */
@Getter
@Setter
@Component
public class StudyQuestionSetProperties {

    private final Map<QuestionArchetype, Integer> archetypeQuota = new EnumMap<>(QuestionArchetype.class);

    /** Số câu mỗi bộ sinh ra. */
    @Value("${study.question-set.target-size:10}")
    private int targetSize = 10;

    /** Trần số câu một bộ được yêu cầu, dùng khi topic cần nhiều hơn {@link #targetSize}. */
    @Value("${study.question-set.max-target-size:20}")
    private int maxTargetSize = 20;

    /** Số câu tối đa gửi vào khối exclusions của prompt. */
    @Value("${study.question-set.existing-text-limit:30}")
    private int existingTextLimit = 30;

    /** Tắt để dừng sinh bộ mới (chỉ phục vụ câu đã có) — dùng khi AI provider sự cố. */
    @Value("${study.question-set.auto-create:true}")
    private boolean autoCreate = true;

    /** Trần số bộ còn hiệu dụng của một cell; đạt trần thì không sinh thêm. */
    @Value("${study.question-set.max-sets-per-cell:8}")
    private int maxSetsPerCell = 8;

    @Value("${study.question-set.archetype-quota.DEFINITION:2}")
    private void definitionQuota(int value) {
        archetypeQuota.put(QuestionArchetype.DEFINITION, value);
    }

    @Value("${study.question-set.archetype-quota.COMPARISON:2}")
    private void comparisonQuota(int value) {
        archetypeQuota.put(QuestionArchetype.COMPARISON, value);
    }

    @Value("${study.question-set.archetype-quota.APPLICATION:2}")
    private void applicationQuota(int value) {
        archetypeQuota.put(QuestionArchetype.APPLICATION, value);
    }

    @Value("${study.question-set.archetype-quota.DEBUGGING:1}")
    private void debuggingQuota(int value) {
        archetypeQuota.put(QuestionArchetype.DEBUGGING, value);
    }

    @Value("${study.question-set.archetype-quota.TRADE_OFF:1}")
    private void tradeOffQuota(int value) {
        archetypeQuota.put(QuestionArchetype.TRADE_OFF, value);
    }

    @Value("${study.question-set.archetype-quota.SCENARIO:2}")
    private void scenarioQuota(int value) {
        archetypeQuota.put(QuestionArchetype.SCENARIO, value);
    }

    /** Chỉ dùng trong test: gán quota trực tiếp vì không có Spring context. */
    public void setArchetypeQuota(Map<QuestionArchetype, Integer> quota) {
        archetypeQuota.clear();
        if (quota != null) {
            archetypeQuota.putAll(quota);
        }
    }
}
