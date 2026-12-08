package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.common.util.SkillKeys;
import com.aiinterview.platform.model.dto.request.CreateQuestionSetRequest;
import com.aiinterview.platform.model.dto.response.StudyQuestionSetResponse;
import com.aiinterview.platform.model.dto.response.StudySubtopicResponse;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.entity.QuestionSet;
import com.aiinterview.platform.model.entity.SkillSubtopic;
import com.aiinterview.platform.model.entity.UserSetUsage;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionReviewStatus;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.model.enums.StudySetStatus;
import com.aiinterview.platform.model.enums.SubtopicStatus;
import com.aiinterview.platform.model.repository.QuestionRepository;
import com.aiinterview.platform.model.repository.QuestionSetRepository;
import com.aiinterview.platform.model.repository.SkillSubtopicRepository;
import com.aiinterview.platform.model.repository.StudyAnswerRepository;
import com.aiinterview.platform.model.repository.UserSetUsageRepository;
import com.aiinterview.platform.service.interview.QuestionBankService;
import com.aiinterview.platform.service.interview.QuestionSetRotationService;
import com.aiinterview.platform.service.interview.StudySetCatalogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Đọc dữ liệu cho màn "user chọn bộ" và tạo bộ theo form.
 *
 * <p>Số câu mỗi bộ được đếm lại từ bảng {@code question} (đã loại câu REJECTED); trạng thái học
 * suy ra từ {@code study_answer.pool_question_id} của user. Một cell tối đa vài bộ nên đọc
 * từng bộ là chấp nhận được, không cần cache (không có Redis trong hệ thống này).</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class StudySetCatalogServiceImpl implements StudySetCatalogService {

    private static final int DEFAULT_TARGET_SIZE = 10;

    private final QuestionSetRepository questionSetRepository;
    private final QuestionRepository questionRepository;
    private final SkillSubtopicRepository skillSubtopicRepository;
    private final StudyAnswerRepository studyAnswerRepository;
    private final UserSetUsageRepository userSetUsageRepository;
    private final QuestionSetRotationService rotationService;
    private final QuestionBankService questionBankService;

    @Value("${study.question-language:en}")
    private String questionLanguage;

    @Override
    @Transactional(readOnly = true)
    public List<StudySubtopicResponse> listSubtopics(String skillName) {
        String skillKey = SkillKeys.normalize(skillName);
        if (skillKey.isEmpty()) {
            return List.of();
        }
        return skillSubtopicRepository
                .findBySkillKeyAndStatusOrderBySortOrderAscIdAsc(skillKey, SubtopicStatus.ACTIVE).stream()
                .map(subtopic -> StudySubtopicResponse.builder()
                        .id(subtopic.getId())
                        .subtopicKey(subtopic.getSubtopicKey())
                        .subtopicName(subtopic.getSubtopicName())
                        .source(subtopic.getSource())
                        .setCount(questionSetRepository.countBySubtopicId(subtopic.getId()))
                        .build())
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<StudyQuestionSetResponse> listSets(Long userId, String skillName, DifficultyLevel difficulty,
                                                   QuestionType type, String language) {
        String skillKey = SkillKeys.normalize(skillName);
        String cellLanguage = normalizeLanguage(language);
        List<Long> orderedIds = rotationService.prioritizedSetIds(
                skillKey, difficulty, type, cellLanguage, userId);
        if (orderedIds.isEmpty()) {
            return List.of();
        }

        Map<Long, QuestionSet> setsById = questionSetRepository.findAllById(orderedIds).stream()
                .collect(Collectors.toMap(QuestionSet::getId, set -> set));
        Set<Long> answered = new HashSet<>(studyAnswerRepository.findAnsweredPoolQuestionIds(userId));
        Map<Long, UserSetUsage> usageBySet = usageOf(userId, orderedIds);

        List<StudyQuestionSetResponse> result = new ArrayList<>(orderedIds.size());
        for (Long setId : orderedIds) {
            QuestionSet set = setsById.get(setId);
            if (set == null) {
                continue;
            }
            result.add(toResponse(set, countStatus(setId, answered), usageBySet.get(setId)));
        }
        return result;
    }

    @Override
    public StudyQuestionSetResponse createSet(Long userId, CreateQuestionSetRequest request) {
        QuestionType type = request.getQuestionType() == null ? QuestionType.ESSAY : request.getQuestionType();
        int targetSize = request.getTargetSize() == null ? DEFAULT_TARGET_SIZE : request.getTargetSize();
        QuestionSet set = questionBankService.createSetForUser(null, request.getSkillName().trim(),
                request.getDifficulty(), type, questionLanguage, targetSize,
                request.getSubtopicKey(), request.getFocus(), userId);
        // Bộ vừa tạo chưa có ai trả lời nên answered = 0; số câu đọc lại từ DB để response không báo 0.
        return toResponse(set, countStatus(set.getId(), Set.of()), null);
    }

    /** Đếm số câu dùng được và số câu user đã trả lời trong một bộ. */
    private SetProgress countStatus(Long setId, Set<Long> answeredPoolIds) {
        List<Question> questions = questionRepository
                .findBySetIdAndReviewStatusNotOrderByArchetypeAscIdAsc(setId, QuestionReviewStatus.REJECTED);
        int answered = (int) questions.stream()
                .filter(question -> answeredPoolIds.contains(question.getId()))
                .count();
        return new SetProgress(questions.size(), answered);
    }

    private Map<Long, UserSetUsage> usageOf(Long userId, List<Long> setIds) {
        Map<Long, UserSetUsage> usageBySet = new HashMap<>();
        if (userId == null) {
            return usageBySet;
        }
        Set<Long> wanted = new HashSet<>(setIds);
        for (UserSetUsage usage : userSetUsageRepository.findByUserId(userId)) {
            if (usage.getSet() != null && wanted.contains(usage.getSet().getId())) {
                usageBySet.put(usage.getSet().getId(), usage);
            }
        }
        return usageBySet;
    }

    private StudyQuestionSetResponse toResponse(QuestionSet set, SetProgress progress, UserSetUsage usage) {
        SkillSubtopic subtopic = set.getSubtopic();
        return StudyQuestionSetResponse.builder()
                .setId(set.getId())
                .setName(set.getSetName())
                .theme(set.getTheme())
                .topic(set.getTheme())
                .subtopicKey(subtopic == null ? null : subtopic.getSubtopicKey())
                .subtopicName(subtopic == null ? null : subtopic.getSubtopicName())
                .difficulty(set.getDifficulty())
                .questionType(set.getQuestionType())
                .language(set.getLanguage())
                .totalQuestions(progress.total())
                .answeredCount(progress.answered())
                .remainingQuestions(Math.max(0, progress.total() - progress.answered()))
                .status(statusOf(progress))
                .lastUsedAt(usage == null ? null : usage.getLastUsedAt())
                .availableAt(usage == null ? null : usage.getAvailableAt())
                .build();
    }

    private StudySetStatus statusOf(SetProgress progress) {
        if (progress.total() > 0 && progress.answered() >= progress.total()) {
            return StudySetStatus.COMPLETED;
        }
        return progress.answered() > 0 ? StudySetStatus.IN_PROGRESS : StudySetStatus.NOT_STARTED;
    }

    private String normalizeLanguage(String language) {
        if (language == null || language.isBlank()) {
            return "en";
        }
        return language.trim().toLowerCase(Locale.ROOT);
    }

    private record SetProgress(int total, int answered) {
    }
}
