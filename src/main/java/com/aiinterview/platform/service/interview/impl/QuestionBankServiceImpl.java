package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.common.util.SkillKeys;
import com.aiinterview.platform.config.StudyQuestionSetProperties;
import com.aiinterview.platform.model.dto.PendingSet;
import com.aiinterview.platform.model.dto.SetGenerationContext;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.entity.QuestionSet;
import com.aiinterview.platform.model.entity.SkillSubtopic;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionSetScope;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.model.repository.QuestionRepository;
import com.aiinterview.platform.model.repository.QuestionSetRepository;
import com.aiinterview.platform.model.repository.SkillSubtopicRepository;
import com.aiinterview.platform.service.interview.AcquireResult;
import com.aiinterview.platform.service.interview.QuestionBankService;
import com.aiinterview.platform.service.interview.QuestionSetRotationService;
import com.aiinterview.platform.service.interview.QuestionSetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Ghép chọn câu (§7.3) với sinh bộ (§7.3.1): câu có sẵn trong cell được cấp trước,
 * chỉ gọi AI khi cell còn chỗ và vẫn thiếu câu.
 *
 * <p>Đây là lớp truy cập ngân hàng câu hỏi trong DB — không có cache. Bộ mới sinh ra được
 * ghi ngay rồi trả cho request hiện tại.</p>
 *
 * <p>{@code position} chỉ còn để giữ chữ ký cho interview: bộ câu hỏi không gắn position (D14).</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class QuestionBankServiceImpl implements QuestionBankService {

    private final QuestionRepository questionRepository;
    private final QuestionSetRepository questionSetRepository;
    private final SkillSubtopicRepository skillSubtopicRepository;
    private final QuestionSetService questionSetService;
    private final QuestionSetRotationService rotationService;
    private final StudyQuestionSetProperties properties;

    @Override
    public AcquireResult acquire(String position, String skillTag, DifficultyLevel difficulty,
                                 QuestionType type, String language, int needed, Long userId) {
        if (needed <= 0) {
            return AcquireResult.empty(needed);
        }
        String skillKey = SkillKeys.normalize(skillTag);
        String cellLanguage = normalizeLanguage(language);

        QuestionSetRotationService.Selection selection =
                rotationService.select(skillKey, difficulty, type, cellLanguage, needed, userId);
        List<Question> picked = new ArrayList<>(selection.questions());
        List<Long> servedSetIds = new ArrayList<>(selection.setIds());
        int reused = picked.size();

        int generated = 0;
        if (picked.size() < needed && canGrowCell(skillKey, difficulty, type, cellLanguage)) {
            generated = topUp(picked, servedSetIds, skillTag, skillKey, difficulty, type, cellLanguage, needed, userId);
        }

        rotationService.markServed(userId, servedSetIds);
        List<Question> assigned = picked.stream().map(this::copyForAssignment).toList();

        log.info("bank cell={}|{}|{}|{} reused={} generated={} need={} served={} sets={}",
                skillKey, difficulty, type, cellLanguage, reused, generated, needed, assigned.size(), servedSetIds);
        return new AcquireResult(assigned, needed, servedSetIds.isEmpty() ? null : servedSetIds.get(0));
    }

    /** Trần cell tính theo số bộ còn hiệu dụng, không theo số câu (spec §7.3 bước 3). */
    private boolean canGrowCell(String skillKey, DifficultyLevel difficulty, QuestionType type, String language) {
        return properties.isAutoCreate()
                && rotationService.usableSetCount(skillKey, difficulty, type, language) < properties.getMaxSetsPerCell();
    }

    /**
     * Sinh thêm một bộ rồi bù vào danh sách đã chọn. Trả về số câu bù được.
     *
     * <p>Va chạm unique {@code (skill_key, content_key)} nghĩa là request khác vừa sinh bộ
     * cùng cell — dùng lại bộ của họ thay vì làm hỏng cả request (§7.2 bước 4).</p>
     */
    private int topUp(List<Question> picked, List<Long> servedSetIds, String skillTag, String skillKey,
                      DifficultyLevel difficulty, QuestionType type, String language, int needed, Long userId) {
        int before = picked.size();
        try {
            FreshSet fresh = createSet(skillTag, skillKey, difficulty, type, language, needed - picked.size());
            mergeUnique(picked, fresh.questions(), needed);
            if (picked.size() > before) {
                servedSetIds.add(0, fresh.setId());
            }
        } catch (DataIntegrityViolationException e) {
            log.warn("Sinh bộ cell {}/{} va chạm unique — chọn lại từ bộ đã có: {}",
                    skillKey, difficulty, e.getMostSpecificCause().getMessage());
            QuestionSetRotationService.Selection retry =
                    rotationService.select(skillKey, difficulty, type, language, needed, userId);
            mergeUnique(picked, retry.questions(), needed);
            for (Long setId : retry.setIds()) {
                if (!servedSetIds.contains(setId)) {
                    servedSetIds.add(setId);
                }
            }
        }
        return picked.size() - before;
    }

    /** Sinh bộ mới và persist subtopic → set → câu (thứ tự bắt buộc vì subtopic_id NOT NULL). */
    private FreshSet createSet(String skillTag, String skillKey, DifficultyLevel difficulty,
                               QuestionType type, String language, int shortfall) {
        SetGenerationContext ctx = new SetGenerationContext(
                skillKey, skillTag, difficulty, type, language, QuestionSetScope.STUDY,
                targetSize(shortfall), List.of(), existingConcepts(skillKey),
                existingThemes(skillKey, difficulty, type, language),
                existingTexts(skillKey, difficulty, type, language),
                properties.getArchetypeQuota());
        PendingSet pending = questionSetService.generate(ctx);

        SkillSubtopic subtopic = pending.set().getSubtopic();
        if (subtopic.getId() == null) {
            pending.set().setSubtopic(skillSubtopicRepository.save(subtopic));
        }
        QuestionSet savedSet = questionSetRepository.save(pending.set());
        List<Question> savedQuestions = questionRepository.saveAll(pending.questions());
        log.info("Sinh bộ '{}' cell={}/{}: {} câu", savedSet.getSetName(), skillKey, difficulty, savedQuestions.size());
        return new FreshSet(savedSet.getId(), savedQuestions);
    }

    private void mergeUnique(List<Question> target, List<Question> incoming, int needed) {
        Set<Long> known = new HashSet<>();
        target.forEach(question -> known.add(question.getId()));
        for (Question question : incoming) {
            if (target.size() >= needed) {
                return;
            }
            if (known.add(question.getId())) {
                target.add(question);
            }
        }
    }

    // Một câu thiếu thì vẫn sinh cả bộ target-size để lần sau khỏi gọi AI, nhưng không vượt trần.
    private int targetSize(int shortfall) {
        int size = Math.max(shortfall, properties.getTargetSize());
        return Math.min(size, Math.max(1, properties.getMaxTargetSize()));
    }

    private List<String> existingConcepts(String skillKey) {
        return skillSubtopicRepository.findBySkillKeyOrderBySortOrderAscIdAsc(skillKey).stream()
                .map(SkillSubtopic::getSubtopicName)
                .toList();
    }

    private List<String> existingThemes(String skillKey, DifficultyLevel difficulty, QuestionType type, String language) {
        return questionSetRepository
                .findBySkillKeyAndDifficultyAndQuestionTypeAndLanguageOrderByIdAsc(skillKey, difficulty, type, language)
                .stream()
                .map(QuestionSet::getTheme)
                .toList();
    }

    private List<String> existingTexts(String skillKey, DifficultyLevel difficulty, QuestionType type, String language) {
        int limit = Math.max(1, properties.getExistingTextLimit());
        return questionRepository
                .findBySkillKeyAndDifficultyAndQuestionTypeAndLanguageAndSetIsNotNullOrderByCreatedAtDesc(
                        skillKey, difficulty, type, language, PageRequest.of(0, limit))
                .stream()
                .map(Question::getQuestionText)
                .toList();
    }

    private record FreshSet(Long setId, List<Question> questions) {
    }

    // Câu gốc trong bank giữ set_id/topic_id để còn tái sử dụng; topic nhận một bản copy riêng.
    // content_key và fingerprint phải NULL ở bản copy, nếu không sẽ vướng unique index.
    private Question copyForAssignment(Question source) {
        return Question.builder()
                .topic(null)
                .set(null)
                .skillTag(source.getSkillTag())
                .skillKey(source.getSkillKey())
                .language(source.getLanguage())
                .difficulty(source.getDifficulty())
                .questionType(source.getQuestionType())
                .questionText(source.getQuestionText())
                .options(source.getOptions())
                .correctAnswer(source.getCorrectAnswer())
                .explanation(source.getExplanation())
                .aiGenerated(source.getAiGenerated())
                .source(source.getSource())
                .cacheKey(null)
                .fingerprint(null)
                .contentKey(null)
                .archetype(source.getArchetype())
                .poolQuestionId(source.getId())
                .timesUsed(0)
                .build();
    }

    private String normalizeLanguage(String language) {
        if (language == null || language.isBlank()) {
            return "en";
        }
        return language.trim().toLowerCase(Locale.ROOT);
    }
}
