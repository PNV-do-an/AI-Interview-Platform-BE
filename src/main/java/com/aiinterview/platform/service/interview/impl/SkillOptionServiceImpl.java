package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.common.util.SkillKeys;
import com.aiinterview.platform.model.dto.response.SkillOptionResponse;
import com.aiinterview.platform.model.entity.UserCv;
import com.aiinterview.platform.model.entity.UserSkill;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.ProficiencyLevel;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.model.repository.UserSkillRepository;
import com.aiinterview.platform.service.interview.SkillOptionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lấy skill từ CV mới nhất để user chọn trước khi sinh program (spec 2026-11-24 §7.10).
 *
 * <p>Không gọi AI và không đọc {@code question_set}: chỉ đọc {@code user_skill} của CV.
 * Khóa chuẩn hóa dùng {@link SkillKeys#normalize(String)} — PHẢI trùng hàm
 * {@code QuestionPoolService.acquire} dùng, nếu lệch thì cell sẽ không khớp.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SkillOptionServiceImpl implements SkillOptionService {

    /** 3 dòng đầu danh sách là gợi ý mặc định của FE. */
    private static final int RECOMMENDED_LIMIT = 3;

    private final UserCvRepository userCvRepository;
    private final UserSkillRepository userSkillRepository;

    @Value("${study.skill-options-limit:8}")
    private int optionLimit;

    @Override
    @Transactional(readOnly = true)
    public List<SkillOptionResponse> getSkillOptions(Long userId) {
        UserCv cv = userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(userId).orElse(null);
        if (cv == null) {
            // Chưa có CV: FE cho user nhập skill tay, BE không đoán (§7.10).
            return List.of();
        }

        // Cùng skillKey sau normalize (VD "NodeJS" / "Node.js") chỉ giữ dòng proficiency cao hơn.
        Map<String, UserSkill> byKey = new LinkedHashMap<>();
        for (UserSkill skill : userSkillRepository.findByCvId(cv.getId())) {
            if (skill.getSkillName() == null) {
                continue;
            }
            String key = SkillKeys.normalize(skill.getSkillName());
            if (key.isEmpty()) {
                continue;
            }
            byKey.merge(key, skill, (current, candidate) ->
                    proficiencyRank(candidate) > proficiencyRank(current) ? candidate : current);
        }

        // Không tự chế điểm "phù hợp": proficiency/số năm trong CV không đủ tin cậy để chấm điểm,
        // nên chỉ dùng để prefill difficulty và sắp xếp theo tên cho ổn định giữa các lần gọi.
        List<Map.Entry<String, UserSkill>> ordered = new ArrayList<>(byKey.entrySet());
        ordered.sort(Comparator.comparing(entry -> entry.getValue().getSkillName().trim(),
                String.CASE_INSENSITIVE_ORDER));

        int limit = Math.max(1, optionLimit);
        List<SkillOptionResponse> options = new ArrayList<>();
        for (Map.Entry<String, UserSkill> entry : ordered) {
            if (options.size() >= limit) {
                break;
            }
            UserSkill skill = entry.getValue();
            options.add(SkillOptionResponse.builder()
                    .skillName(skill.getSkillName().trim())
                    .skillKey(entry.getKey())
                    .recommended(options.size() < RECOMMENDED_LIMIT)
                    .suggestedDifficulty(toDifficulty(skill.getProficiencyLevel()))
                    .build());
        }
        log.debug("skill-options user={} cv={} trả {} dòng", userId, cv.getId(), options.size());
        return options;
    }

    /** Chỉ để gộp dòng trùng: proficiency cao hơn thắng, dòng chưa xác định level xếp cuối. */
    private int proficiencyRank(UserSkill skill) {
        return skill.getProficiencyLevel() == null ? -1 : skill.getProficiencyLevel().ordinal();
    }

    private DifficultyLevel toDifficulty(ProficiencyLevel proficiency) {
        if (proficiency == null) {
            return DifficultyLevel.INTERMEDIATE;
        }
        return switch (proficiency) {
            case BEGINNER -> DifficultyLevel.BEGINNER;
            case ADVANCED, EXPERT -> DifficultyLevel.ADVANCED;
            default -> DifficultyLevel.INTERMEDIATE;
        };
    }
}
