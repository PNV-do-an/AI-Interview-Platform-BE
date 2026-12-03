package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.entity.QuestionSet;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.entity.UserSetUsage;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionReviewStatus;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.model.repository.QuestionRepository;
import com.aiinterview.platform.model.repository.QuestionSetRepository;
import com.aiinterview.platform.model.repository.StudyAnswerRepository;
import com.aiinterview.platform.model.repository.UserRepository;
import com.aiinterview.platform.model.repository.UserSetUsageRepository;
import com.aiinterview.platform.service.interview.QuestionSetRotationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Chọn câu trong cell theo thứ tự ưu tiên bộ (spec 2026-11-24 §7.3).
 *
 * <p>Sắp thứ tự bằng Java thay vì JPQL {@code CASE}: một cell bị chặn trần
 * ({@code max-sets-per-cell}) nên số bộ tối đa vài chục, đọc hết rồi sort rẻ hơn và
 * kiểm thử được không cần DB thật.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class QuestionSetRotationServiceImpl implements QuestionSetRotationService {

    // Mốc so sánh cho bộ chưa có available_at: coi như "cũ nhất" để bộ đang làm dở vẫn được
    // cấp lại câu khác, đúng như COALESCE(available_at, '1970-01-01') trong spec §7.3.
    private static final LocalDateTime EPOCH = LocalDateTime.of(1970, 1, 1, 0, 0);

    private final QuestionSetRepository questionSetRepository;
    private final QuestionRepository questionRepository;
    private final UserSetUsageRepository userSetUsageRepository;
    private final StudyAnswerRepository studyAnswerRepository;
    private final UserRepository userRepository;

    @Override
    public Selection select(String skillKey, DifficultyLevel difficulty, QuestionType type,
                            String language, int needed, Long userId) {
        if (needed <= 0) {
            return Selection.empty();
        }
        List<QuestionSet> ordered = prioritizedSets(skillKey, difficulty, type, language, userId);
        if (ordered.isEmpty()) {
            return Selection.empty();
        }

        Set<Long> answered = answeredPoolIds(userId);
        List<Question> picked = new ArrayList<>(needed);
        List<Long> usedSetIds = new ArrayList<>();
        for (QuestionSet set : ordered) {
            if (picked.size() >= needed) {
                break;
            }
            int before = picked.size();
            for (Question question : servableQuestions(set.getId())) {
                if (picked.size() >= needed) {
                    break;
                }
                if (answered.contains(question.getId())) {
                    continue;
                }
                picked.add(question);
            }
            if (picked.size() > before) {
                usedSetIds.add(set.getId());
            }
        }

        log.debug("rotation cell={}|{}|{}|{} need={} picked={} sets={}",
                skillKey, difficulty, type, language, needed, picked.size(), usedSetIds);
        return new Selection(picked, usedSetIds);
    }

    @Override
    public long usableSetCount(String skillKey, DifficultyLevel difficulty, QuestionType type, String language) {
        return setsOfCell(skillKey, difficulty, type, language).stream()
                // Bộ toàn câu REJECTED không được tính: nếu tính, cell "đầy" mà không cấp được câu.
                .filter(set -> questionRepository.countBySetIdAndReviewStatusNot(
                        set.getId(), QuestionReviewStatus.REJECTED) > 0)
                .count();
    }

    @Override
    public List<Long> prioritizedSetIds(String skillKey, DifficultyLevel difficulty, QuestionType type,
                                        String language, Long userId) {
        return prioritizedSets(skillKey, difficulty, type, language, userId).stream()
                .map(QuestionSet::getId)
                .toList();
    }

    @Override
    public void markServed(Long userId, List<Long> setIds) {
        if (userId == null || setIds == null || setIds.isEmpty()) {
            return;
        }
        // UserRepository là interface nghiệp vụ (không phải JpaRepository) nên không có getReferenceById.
        User user = userRepository.findById(userId).orElse(null);
        if (user == null) {
            log.warn("Không tìm thấy user {} để ghi user_set_usage — bỏ qua bước ghi usage", userId);
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        for (Long setId : setIds) {
            UserSetUsage usage = userSetUsageRepository.findByUserIdAndSetId(userId, setId)
                    .orElseGet(() -> UserSetUsage.builder()
                            .user(user)
                            .set(questionSetRepository.getReferenceById(setId))
                            .useCount(0)
                            .build());
            usage.setUseCount((usage.getUseCount() == null ? 0 : usage.getUseCount()) + 1);
            usage.setLastUsedAt(now);
            // NULL = đang làm dở; available_at chỉ được tính lại khi topic hoàn thành (spec §4.7).
            usage.setAvailableAt(null);
            userSetUsageRepository.save(usage);

            questionSetRepository.findById(setId).ifPresent(set -> {
                set.setTimesUsed((set.getTimesUsed() == null ? 0 : set.getTimesUsed()) + 1);
                questionSetRepository.save(set);
            });
        }
    }

    /** Bộ của cell, sắp theo: chưa nhận → available_at cũ nhất → ít dùng → id. */
    private List<QuestionSet> prioritizedSets(String skillKey, DifficultyLevel difficulty,
                                              QuestionType type, String language, Long userId) {
        List<QuestionSet> sets = setsOfCell(skillKey, difficulty, type, language);
        if (sets.isEmpty()) {
            return List.of();
        }
        Map<Long, UserSetUsage> usageBySet = usageBySet(userId, sets);
        return sets.stream()
                .sorted(Comparator
                        .comparingInt((QuestionSet set) -> usageBySet.containsKey(set.getId()) ? 1 : 0)
                        .thenComparing(set -> availableAt(usageBySet.get(set.getId())))
                        .thenComparingInt(set -> set.getTimesUsed() == null ? 0 : set.getTimesUsed())
                        .thenComparing(QuestionSet::getId))
                .toList();
    }

    private Map<Long, UserSetUsage> usageBySet(Long userId, List<QuestionSet> sets) {
        Map<Long, UserSetUsage> usageBySet = new HashMap<>();
        if (userId == null) {
            return usageBySet;
        }
        Set<Long> setIds = new HashSet<>();
        sets.forEach(set -> setIds.add(set.getId()));
        for (UserSetUsage usage : userSetUsageRepository.findByUserId(userId)) {
            // getId() trên proxy lazy không khởi tạo entity — an toàn ngoài transaction.
            if (usage.getSet() != null && setIds.contains(usage.getSet().getId())) {
                usageBySet.put(usage.getSet().getId(), usage);
            }
        }
        return usageBySet;
    }

    private LocalDateTime availableAt(UserSetUsage usage) {
        if (usage == null || usage.getAvailableAt() == null) {
            return EPOCH;
        }
        return usage.getAvailableAt();
    }

    private Set<Long> answeredPoolIds(Long userId) {
        if (userId == null) {
            return Set.of();
        }
        return new HashSet<>(studyAnswerRepository.findAnsweredPoolQuestionIds(userId));
    }

    private List<Question> servableQuestions(Long setId) {
        return questionRepository.findBySetIdAndReviewStatusNotOrderByArchetypeAscIdAsc(
                setId, QuestionReviewStatus.REJECTED);
    }

    private List<QuestionSet> setsOfCell(String skillKey, DifficultyLevel difficulty,
                                         QuestionType type, String language) {
        return questionSetRepository
                .findBySkillKeyAndDifficultyAndQuestionTypeAndLanguageOrderByIdAsc(
                        skillKey, difficulty, type, language);
    }
}
