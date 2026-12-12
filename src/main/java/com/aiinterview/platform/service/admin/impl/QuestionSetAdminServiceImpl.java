package com.aiinterview.platform.service.admin.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ConflictException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.common.util.QuestionContentKey;
import com.aiinterview.platform.common.util.SkillKeys;
import com.aiinterview.platform.config.StudyQuestionSetProperties;
import com.aiinterview.platform.model.dto.PendingSet;
import com.aiinterview.platform.model.dto.SetGenerationContext;
import com.aiinterview.platform.model.dto.request.AdminQuestionCreateRequest;
import com.aiinterview.platform.model.dto.request.AdminQuestionSetCreateRequest;
import com.aiinterview.platform.model.dto.request.AdminQuestionSetUpdateRequest;
import com.aiinterview.platform.model.dto.request.AdminQuestionUpdateRequest;
import com.aiinterview.platform.model.dto.request.SubtopicUpdateRequest;
import com.aiinterview.platform.model.dto.response.AdminQuestionResponse;
import com.aiinterview.platform.model.dto.response.AdminQuestionSetResponse;
import com.aiinterview.platform.model.dto.response.QuestionDuplicateResponse;
import com.aiinterview.platform.model.dto.response.SkillSubtopicResponse;
import com.aiinterview.platform.model.dto.response.SubtopicCoverageResponse;
import com.aiinterview.platform.model.dto.response.SubtopicSuggestionResponse;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.entity.QuestionSet;
import com.aiinterview.platform.model.entity.SkillSubtopic;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import com.aiinterview.platform.model.enums.QuestionReviewStatus;
import com.aiinterview.platform.model.enums.QuestionSetScope;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.model.enums.SubtopicSource;
import com.aiinterview.platform.model.enums.SubtopicStatus;
import com.aiinterview.platform.model.repository.QuestionRepository;
import com.aiinterview.platform.model.repository.QuestionSetRepository;
import com.aiinterview.platform.model.repository.SkillSubtopicRepository;
import com.aiinterview.platform.model.repository.UserRepository;
import com.aiinterview.platform.model.repository.UserSetUsageRepository;
import com.aiinterview.platform.security.utils.SecurityUtils;
import com.aiinterview.platform.service.infra.OpenAiClient;
import com.aiinterview.platform.service.admin.QuestionSetAdminService;
import com.aiinterview.platform.service.interview.QuestionSetService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.EnumMap;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Hậu kiểm ngân hàng câu hỏi (spec 2026-11-24 §7.1, §7.4, §7.7, §7.9).
 *
 * <p>Chỉ {@link #createSet} gọi AI, và lần gọi đó nằm ngoài transaction (spec §7.2): TX ngắn
 * chỉ dùng cho bước ghi subtopic → set → câu.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class QuestionSetAdminServiceImpl implements QuestionSetAdminService {

    // Bằng độ dài cột question_set.set_name
    private static final int MAX_SET_NAME_LENGTH = 120;
    private static final int MAX_SUBTOPIC_NAME_LENGTH = 120;
    private static final String DEFAULT_LANGUAGE = "en";

    private final QuestionRepository questionRepository;
    private final QuestionSetRepository questionSetRepository;
    private final SkillSubtopicRepository skillSubtopicRepository;
    private final QuestionSetService questionSetService;
    private final StudyQuestionSetProperties properties;
    private final UserRepository userRepository;
    private final UserSetUsageRepository userSetUsageRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final OpenAiClient openAiClient;

    @Override
    public List<SubtopicSuggestionResponse> suggestSubtopics(String rawSkillKey, String language) {
        String skillKey = requireSkillKey(rawSkillKey);
        String normalizedLanguage = normalizeLanguage(language);
        List<SkillSubtopic> existing = skillSubtopicRepository
                .findBySkillKeyOrderBySortOrderAscIdAsc(skillKey).stream()
                .filter(item -> item.getStatus() == SubtopicStatus.ACTIVE)
                .toList();

        Map<String, SubtopicSuggestionResponse> suggestions = new LinkedHashMap<>();
        existing.forEach(item -> suggestions.put(item.getSubtopicKey(), SubtopicSuggestionResponse.builder()
                .key(item.getSubtopicKey())
                .name(item.getSubtopicName())
                .reason("Đã có trong taxonomy hiện tại của skill")
                .build()));

        try {
            String prompt = "Suggest up to 8 distinct study subtopics for the technical skill '" + rawSkillKey.trim()
                    + "'. Language: " + normalizedLanguage + ". Return JSON only as {\"suggestions\":[{\"key\":\"slug\",\"name\":\"display name\",\"reason\":\"short reason\"}]}."
                    + " Do not repeat these existing subtopics: "
                    + existing.stream().map(SkillSubtopic::getSubtopicName).collect(Collectors.joining(", "));
            var root = openAiClient.chatJson(prompt);
            var array = root.isArray() ? root : root.path("suggestions");
            if (array.isArray()) {
                array.forEach(item -> {
                    String key = SkillKeys.normalize(item.path("key").asText(""));
                    String name = item.path("name").asText("").trim();
                    if (!key.isBlank() && !name.isBlank()) {
                        suggestions.putIfAbsent(key, SubtopicSuggestionResponse.builder()
                                .key(key)
                                .name(name)
                                .reason(item.path("reason").asText("AI đề xuất theo skill").trim())
                                .build());
                    }
                });
            }
        } catch (RuntimeException ex) {
            log.warn("Không lấy được AI suggestion cho skill {}: {}", skillKey, ex.getMessage());
        }

        if (suggestions.isEmpty()) {
            fallbackSubtopics(rawSkillKey).forEach(item -> suggestions.putIfAbsent(item.getKey(), item));
        }
        return suggestions.values().stream().limit(12).toList();
    }

    @Override
    public AdminQuestionSetResponse createSet(AdminQuestionSetCreateRequest request) {
        String skillKey = requireSkillKey(request.getSkillName());
        String language = normalizeLanguage(request.getLanguage());
        int targetSize = resolveTargetSize(request.getTargetSize());
        Map<QuestionArchetype, Integer> archetypeQuota = resolveArchetypeQuota(request.getArchetypes(), targetSize);
        // Admin chỉ định subtopic: tạo row ADMIN trước để AI bị ràng buộc vào đúng nhãn (§7.3.1).
        SkillSubtopic requested = request.getSubtopicKey() == null
                ? null
                : requireOrCreateAdminSubtopic(skillKey, request.getSubtopicKey());

        SetGenerationContext ctx = new SetGenerationContext(skillKey, request.getSkillName().trim(),
                request.getDifficulty(), request.getQuestionType(), language, request.getScope(), targetSize,
                List.of(), existingConcepts(skillKey),
                existingThemes(skillKey, request.getDifficulty(), request.getQuestionType(), language),
                existingTexts(skillKey, request.getDifficulty(), request.getQuestionType(), language),
                archetypeQuota);
        PendingSet pending = questionSetService.generate(ctx);
        if (requested != null) {
            pending.set().setSubtopic(requested);
        }
        pending.set().setCreatedBy(currentAdminId());
        applyRequestedName(pending.set(), request.getSetNames());

        StoredSet stored = transactionTemplate.execute(status -> persist(pending));
        if (stored == null) {
            throw new IllegalStateException("Không lưu được bộ câu hỏi");
        }
        log.info("Admin {} tạo bộ '{}' cell={}|{}|{}|{}: {} câu", stored.set().getCreatedBy(),
                stored.set().getSetName(), skillKey, request.getDifficulty(), request.getQuestionType(),
                language, stored.questions().size());
        return toDetail(stored.set(), stored.questions());
    }

    @Override
    @Transactional
    public AdminQuestionResponse addQuestion(Long setId, AdminQuestionCreateRequest request) {
        QuestionSet set = requireSet(setId);
        String text = request.getQuestionText().trim();
        String contentKey = QuestionContentKey.of(text);
        if (contentKey == null) {
            throw new BadRequestException("questionText không sinh được content_key");
        }
        if (questionRepository.existsBySkillKeyAndContentKey(set.getSkillKey(), contentKey)) {
            throw new ConflictException("Câu hỏi này đã có trong cell của skill " + set.getSkillKey());
        }
        Question question = Question.builder()
                .set(set)
                .topic(null)
                .skillTag(set.getSkillName() == null || set.getSkillName().isBlank()
                        ? set.getSkillKey() : set.getSkillName())
                .skillKey(set.getSkillKey())
                .language(set.getLanguage())
                .difficulty(set.getDifficulty())
                .questionType(set.getQuestionType())
                .questionText(text)
                .options(serializeOptions(request.getOptions()))
                .correctAnswer(request.getCorrectAnswer())
                .explanation(request.getExplanation())
                .aiGenerated(false)
                .source("ADMIN")
                .fingerprint(SkillKeys.fingerprint(set.getSkillKey(), set.getDifficulty(),
                        set.getQuestionType(), set.getLanguage(), text))
                .archetype(request.getArchetype() == null ? QuestionArchetype.DEFINITION : request.getArchetype())
                .contentKey(contentKey)
                // Admin tạo thì duyệt luôn; không cập nhật archetype_quota vì quota chỉ là ảnh chụp lúc AI sinh.
                .reviewStatus(QuestionReviewStatus.APPROVED)
                .timesUsed(0)
                .build();
        Question saved = questionRepository.save(question);
        log.info("Admin thêm câu {} vào bộ {} (cell {})", saved.getId(), set.getSetName(), set.getSkillKey());
        return toQuestion(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<AdminQuestionSetResponse> getSets(String skillKey, DifficultyLevel difficulty,
                                                  QuestionSetScope scope, Pageable pageable) {
        String key = skillKey == null || skillKey.isBlank() ? null : SkillKeys.normalize(skillKey);
        return questionSetRepository.search(key, difficulty, scope, pageable).map(this::toSummary);
    }

    @Override
    @Transactional(readOnly = true)
    public AdminQuestionSetResponse getSet(Long setId) {
        QuestionSet set = requireSet(setId);
        List<Question> questions = questionRepository.findBySetIdOrderByArchetypeAscIdAsc(setId);
        return toDetail(set, questions);
    }

    @Override
    @Transactional
    public AdminQuestionSetResponse updateSet(Long setId, AdminQuestionSetUpdateRequest request) {
        QuestionSet set = requireSet(setId);
        String setName = request.getSetName().trim();
        String theme = request.getTheme().trim();
        if (questionSetRepository.findBySetNameAndIdNot(setName, setId).isPresent()) {
            throw new ConflictException("setName đã tồn tại");
        }
        set.setSetName(setName);
        set.setTheme(theme);
        return toDetail(set, questionRepository.findBySetIdOrderByArchetypeAscIdAsc(setId));
    }

    @Override
    @Transactional
    public void deleteSet(Long setId) {
        QuestionSet set = requireSet(setId);
        if (!userSetUsageRepository.findBySetId(setId).isEmpty()) {
            throw new ConflictException("Không thể xóa question set đã được user sử dụng");
        }
        questionRepository.deleteAll(questionRepository.findBySetIdOrderByArchetypeAscIdAsc(setId));
        questionSetRepository.delete(set);
    }

    @Override
    @Transactional
    public AdminQuestionResponse updateQuestionReviewStatus(Long setId, Long questionId,
                                                            QuestionReviewStatus reviewStatus) {
        if (reviewStatus == null) {
            throw new BadRequestException("reviewStatus không được để trống");
        }
        Question question = questionRepository.findByIdAndSetId(questionId, setId)
                .orElseThrow(() -> new ResourceNotFoundException("Câu hỏi không thuộc bộ " + setId));
        question.setReviewStatus(reviewStatus);
        return toQuestion(questionRepository.save(question));
    }

    @Override
    @Transactional
    public AdminQuestionResponse updateQuestion(Long setId, Long questionId, AdminQuestionUpdateRequest request) {
        Question question = questionRepository.findByIdAndSetId(questionId, setId)
                .orElseThrow(() -> new ResourceNotFoundException("Câu hỏi không thuộc bộ " + setId));
        String text = request.getQuestionText().trim();
        String contentKey = QuestionContentKey.of(text);
        if (contentKey == null) {
            throw new BadRequestException("questionText không sinh được content_key");
        }
        if (questionRepository.existsBySkillKeyAndContentKeyAndIdNot(question.getSkillKey(), contentKey, questionId)) {
            throw new ConflictException("Câu hỏi này đã có trong cell của skill " + question.getSkillKey());
        }
        question.setQuestionText(text);
        question.setCorrectAnswer(request.getCorrectAnswer());
        question.setExplanation(request.getExplanation());
        question.setOptions(serializeOptions(request.getOptions()));
        if (request.getArchetype() != null) {
            question.setArchetype(request.getArchetype());
        }
        question.setContentKey(contentKey);
        question.setFingerprint(SkillKeys.fingerprint(question.getSkillKey(), question.getDifficulty(),
                question.getQuestionType(), question.getLanguage(), text));
        return toQuestion(questionRepository.save(question));
    }

    @Override
    @Transactional(readOnly = true)
    public List<QuestionDuplicateResponse> findDuplicates(String skillKey) {
        String key = requireSkillKey(skillKey);
        return questionRepository.findCrossSetDuplicates(key).stream()
                .map(row -> QuestionDuplicateResponse.builder()
                        .skillKey(row.getSkillKey())
                        .contentKey(row.getContentKey())
                        .setCount(row.getSetCount())
                        .questionCount(row.getQuestionCount())
                        .build())
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public SubtopicCoverageResponse getCoverage(String skillKey) {
        String key = requireSkillKey(skillKey);
        List<SubtopicCoverageResponse.Row> rows = skillSubtopicRepository
                .findBySkillKeyOrderBySortOrderAscIdAsc(key).stream()
                .filter(subtopic -> subtopic.getStatus() == SubtopicStatus.ACTIVE)
                .map(this::toCoverageRow)
                .toList();
        return new SubtopicCoverageResponse(key, rows);
    }

    @Override
    @Transactional
    public List<SkillSubtopicResponse> saveSubtopics(String skillKey, List<SubtopicUpdateRequest.Item> items) {
        String key = requireSkillKey(skillKey);
        if (items == null || items.isEmpty()) {
            throw new BadRequestException("subtopics không được để trống");
        }
        int order = 0;
        for (SubtopicUpdateRequest.Item item : items) {
            String subtopicKey = SkillKeys.normalize(item.getKey());
            if (subtopicKey.isEmpty()) {
                throw new BadRequestException("key subtopic không hợp lệ: " + item.getKey());
            }
            // Không dùng lambda: biến đếm `order` thay đổi mỗi vòng nên không effectively final.
            SkillSubtopic subtopic = skillSubtopicRepository
                    .findBySkillKeyAndSubtopicKey(key, subtopicKey)
                    .orElse(null);
            if (subtopic == null) {
                subtopic = SkillSubtopic.builder()
                        .skillKey(key)
                        .subtopicKey(subtopicKey)
                        .sortOrder(order)
                        .build();
            }
            subtopic.setSubtopicName(trimName(item.getName(), subtopicKey));
            // PUT .../subtopics chỉ ghi source = ADMIN, không xoá row đang được question_set tham chiếu.
            subtopic.setSource(SubtopicSource.ADMIN);
            subtopic.setStatus(SubtopicStatus.ACTIVE);
            if (subtopic.getSortOrder() == null) {
                subtopic.setSortOrder(order);
            }
            skillSubtopicRepository.save(subtopic);
            order++;
        }
        return listSubtopics(key);
    }

    @Override
    @Transactional
    public SkillSubtopicResponse renameSubtopic(Long id, String name) {
        if (name == null || name.isBlank()) {
            throw new BadRequestException("name không được để trống");
        }
        SkillSubtopic subtopic = requireSubtopic(id);
        subtopic.setSubtopicName(trimName(name, subtopic.getSubtopicKey()));
        return toSubtopic(subtopicRepositorySave(subtopic));
    }

    @Override
    @Transactional
    public SkillSubtopicResponse promoteSubtopic(Long id) {
        SkillSubtopic subtopic = requireSubtopic(id);
        if (subtopic.getStatus() == SubtopicStatus.MERGED) {
            throw new BadRequestException("Nhãn đã gộp thì không promote được");
        }
        subtopic.setSource(SubtopicSource.ADMIN);
        return toSubtopic(subtopicRepositorySave(subtopic));
    }

    @Override
    @Transactional
    public SkillSubtopicResponse mergeSubtopic(Long id, Long targetId) {
        if (targetId == null) {
            throw new BadRequestException("targetId không được để trống");
        }
        SkillSubtopic source = requireSubtopic(id);
        SkillSubtopic target = requireSubtopic(targetId);
        if (Objects.equals(source.getId(), target.getId())) {
            throw new BadRequestException("Không gộp nhãn vào chính nó");
        }
        if (!Objects.equals(source.getSkillKey(), target.getSkillKey())) {
            throw new BadRequestException("Chỉ gộp được hai nhãn cùng skill");
        }
        if (target.getStatus() != SubtopicStatus.ACTIVE) {
            throw new BadRequestException("Subtopic đích đã gộp hoặc không còn dùng");
        }
        List<QuestionSet> sets = questionSetRepository.findBySubtopicId(source.getId());
        sets.forEach(set -> set.setSubtopic(target));
        questionSetRepository.saveAll(sets);
        source.setStatus(SubtopicStatus.MERGED);
        subtopicRepositorySave(source);
        log.info("Gộp subtopic {} ({}) vào {} ({}): {} bộ được repoint", source.getSubtopicKey(),
                source.getId(), target.getSubtopicKey(), target.getId(), sets.size());
        return toSubtopic(target);
    }

    private StoredSet persist(PendingSet pending) {
        SkillSubtopic subtopic = pending.set().getSubtopic();
        if (subtopic.getId() == null) {
            subtopic = skillSubtopicRepository.save(subtopic);
            pending.set().setSubtopic(subtopic);
        }
        QuestionSet saved = questionSetRepository.save(pending.set());
        List<Question> savedQuestions = questionRepository.saveAll(pending.questions());
        return new StoredSet(saved, savedQuestions);
    }

    private SkillSubtopic requireOrCreateAdminSubtopic(String skillKey, String rawKey) {
        String subtopicKey = SkillKeys.normalize(rawKey);
        if (subtopicKey.isEmpty()) {
            throw new BadRequestException("subtopicKey không hợp lệ");
        }
        return skillSubtopicRepository.findBySkillKeyAndSubtopicKey(skillKey, subtopicKey)
                .orElseGet(() -> skillSubtopicRepository.save(SkillSubtopic.builder()
                        .skillKey(skillKey)
                        .subtopicKey(subtopicKey)
                        .subtopicName(trimName(rawKey, subtopicKey))
                        .source(SubtopicSource.ADMIN)
                        .status(SubtopicStatus.ACTIVE)
                        .sortOrder(skillSubtopicRepository.findBySkillKeyOrderBySortOrderAscIdAsc(skillKey).size())
                        .build()));
    }

    /** Tên bộ admin đặt trước; trùng UNIQUE thì bỏ qua và giữ tên do BE cấp (§4.6). */
    private void applyRequestedName(QuestionSet set, List<String> setNames) {
        if (setNames == null) {
            return;
        }
        for (String candidate : setNames) {
            if (candidate == null || candidate.isBlank()) {
                continue;
            }
            String name = candidate.trim();
            if (name.length() > MAX_SET_NAME_LENGTH) {
                name = name.substring(0, MAX_SET_NAME_LENGTH);
            }
            if (questionSetRepository.findBySetName(name).isEmpty()) {
                set.setSetName(name);
                return;
            }
            log.warn("set_name '{}' đã tồn tại — thử tên kế tiếp", name);
        }
    }

    private SubtopicCoverageResponse.Row toCoverageRow(SkillSubtopic subtopic) {
        long sets = questionSetRepository.countBySubtopicId(subtopic.getId());
        long questions = questionRepository.countBySetSubtopicId(subtopic.getId());
        String state = subtopic.getSource() == SubtopicSource.AI_SUGGESTED
                ? "REVIEW"
                : sets == 0 ? "MISSING" : "OK";
        return SubtopicCoverageResponse.Row.builder()
                .subtopicId(subtopic.getId())
                .subtopicKey(subtopic.getSubtopicKey())
                .subtopicName(subtopic.getSubtopicName())
                .source(subtopic.getSource())
                .status(subtopic.getStatus())
                .setCount(sets)
                .questionCount(questions)
                .state(state)
                .message(coverageMessage(state))
                .build();
    }

    private String coverageMessage(String state) {
        return switch (state) {
            case "MISSING" -> "MISSING";
            case "REVIEW" -> "cần admin xem lại";
            default -> "đủ";
        };
    }

    private AdminQuestionSetResponse toSummary(QuestionSet set) {
        long total = questionRepository.countBySetId(set.getId());
        long servable = questionRepository.countBySetIdAndReviewStatusNot(set.getId(), QuestionReviewStatus.REJECTED);
        SkillSubtopic subtopic = set.getSubtopic();
        return AdminQuestionSetResponse.builder()
                .id(set.getId())
                .setName(set.getSetName())
                .scope(set.getScope())
                .skillKey(set.getSkillKey())
                .skillName(set.getSkillName())
                .difficulty(set.getDifficulty())
                .questionType(set.getQuestionType())
                .language(set.getLanguage())
                .theme(set.getTheme())
                .subtopicId(subtopic == null ? null : subtopic.getId())
                .subtopicKey(subtopic == null ? null : subtopic.getSubtopicKey())
                .subtopicName(subtopic == null ? null : subtopic.getSubtopicName())
                .subtopicSource(subtopic == null ? null : subtopic.getSource())
                .timesUsed(set.getTimesUsed())
                .questionCount(total)
                .rejectedCount(total - servable)
                .createdAt(set.getCreatedAt())
                .build();
    }

    private AdminQuestionSetResponse toDetail(QuestionSet set, List<Question> questions) {
        AdminQuestionSetResponse response = toSummary(set);
        response.setQuestionCount(questions.size());
        response.setRejectedCount(questions.stream()
                .filter(question -> question.getReviewStatus() == QuestionReviewStatus.REJECTED)
                .count());
        response.setQuestions(questions.stream().map(this::toQuestion).toList());
        response.setDuplicateWarnings(duplicatesOf(set.getSkillKey(), questions));
        return response;
    }

    /** Chỉ giữ cảnh báo trùng của những content_key đang có trong bộ này. */
    private List<QuestionDuplicateResponse> duplicatesOf(String skillKey, List<Question> questions) {
        Set<String> contentKeys = questions.stream()
                .map(Question::getContentKey)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (contentKeys.isEmpty()) {
            return List.of();
        }
        return findDuplicates(skillKey).stream()
                .filter(duplicate -> contentKeys.contains(duplicate.getContentKey()))
                .toList();
    }

    private AdminQuestionResponse toQuestion(Question question) {
        return AdminQuestionResponse.builder()
                .id(question.getId())
                .questionText(question.getQuestionText())
                .options(question.getOptions())
                .correctAnswer(question.getCorrectAnswer())
                .explanation(question.getExplanation())
                .archetype(question.getArchetype())
                .reviewStatus(question.getReviewStatus())
                .aiGenerated(question.getAiGenerated())
                .source(question.getSource())
                .createdAt(question.getCreatedAt())
                .build();
    }

    private List<SkillSubtopicResponse> listSubtopics(String skillKey) {
        return skillSubtopicRepository.findBySkillKeyOrderBySortOrderAscIdAsc(skillKey).stream()
                .map(this::toSubtopic)
                .toList();
    }

    private SkillSubtopicResponse toSubtopic(SkillSubtopic subtopic) {
        return SkillSubtopicResponse.builder()
                .id(subtopic.getId())
                .skillKey(subtopic.getSkillKey())
                .subtopicKey(subtopic.getSubtopicKey())
                .subtopicName(subtopic.getSubtopicName())
                .source(subtopic.getSource())
                .status(subtopic.getStatus())
                .sortOrder(subtopic.getSortOrder())
                .build();
    }

    private SkillSubtopic subtopicRepositorySave(SkillSubtopic subtopic) {
        return skillSubtopicRepository.save(subtopic);
    }

    private List<String> existingConcepts(String skillKey) {
        return skillSubtopicRepository.findBySkillKeyOrderBySortOrderAscIdAsc(skillKey).stream()
                .map(SkillSubtopic::getSubtopicName)
                .toList();
    }

    private List<String> existingThemes(String skillKey, DifficultyLevel difficulty, QuestionType type,
                                        String language) {
        return questionSetRepository
                .findBySkillKeyAndDifficultyAndQuestionTypeAndLanguageOrderByIdAsc(skillKey, difficulty, type, language)
                .stream()
                .map(QuestionSet::getTheme)
                .toList();
    }

    private List<String> existingTexts(String skillKey, DifficultyLevel difficulty, QuestionType type,
                                       String language) {
        int limit = Math.max(1, properties.getExistingTextLimit());
        return questionRepository
                .findBySkillKeyAndDifficultyAndQuestionTypeAndLanguageAndSetIsNotNullOrderByCreatedAtDesc(
                        skillKey, difficulty, type, language, PageRequest.of(0, limit))
                .stream()
                .map(Question::getQuestionText)
                .toList();
    }

    private String serializeOptions(List<String> options) {
        if (options == null || options.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(options);
        } catch (JsonProcessingException e) {
            throw new BadRequestException("options không serialize được: " + e.getOriginalMessage());
        }
    }

    private QuestionSet requireSet(Long setId) {
        return questionSetRepository.findById(setId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bộ câu hỏi " + setId));
    }

    private SkillSubtopic requireSubtopic(Long id) {
        return skillSubtopicRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy subtopic " + id));
    }

    private String requireSkillKey(String rawSkill) {
        String skillKey = SkillKeys.normalize(rawSkill);
        if (skillKey.isEmpty()) {
            throw new BadRequestException("skillName/skillKey không hợp lệ");
        }
        return skillKey;
    }

    private int resolveTargetSize(Integer requested) {
        int fallback = Math.max(1, properties.getTargetSize());
        if (requested == null) {
            return fallback;
        }
        return Math.min(Math.max(1, requested), Math.max(1, properties.getMaxTargetSize()));
    }

    private Map<QuestionArchetype, Integer> resolveArchetypeQuota(List<QuestionArchetype> requested, int targetSize) {
        if (requested == null || requested.isEmpty()) {
            return properties.getArchetypeQuota();
        }
        List<QuestionArchetype> distinct = requested.stream().distinct().toList();
        EnumMap<QuestionArchetype, Integer> quota = new EnumMap<>(QuestionArchetype.class);
        int base = Math.max(1, targetSize / distinct.size());
        int remainder = Math.max(0, targetSize - base * distinct.size());
        for (QuestionArchetype archetype : distinct) {
            quota.put(archetype, base + (remainder-- > 0 ? 1 : 0));
        }
        return quota;
    }

    private String normalizeLanguage(String language) {
        if (language == null || language.isBlank()) {
            return DEFAULT_LANGUAGE;
        }
        return language.trim().toLowerCase(Locale.ROOT);
    }

    private List<SubtopicSuggestionResponse> fallbackSubtopics(String skillName) {
        String label = skillName == null || skillName.isBlank() ? "skill" : skillName.trim();
        return List.of(
                suggestion("fundamentals", "Fundamentals", label + " fundamentals"),
                suggestion("core-concepts", "Core Concepts", "Các khái niệm cốt lõi của " + label),
                suggestion("application", "Application", "Áp dụng " + label + " vào bài toán thực tế"),
                suggestion("testing", "Testing", "Kiểm thử và đảm bảo chất lượng với " + label),
                suggestion("performance", "Performance", "Hiệu năng và tối ưu hóa " + label));
    }

    private SubtopicSuggestionResponse suggestion(String key, String name, String reason) {
        return SubtopicSuggestionResponse.builder().key(key).name(name).reason(reason).build();
    }

    private String trimName(String name, String fallback) {
        String value = name == null || name.isBlank() ? fallback : name.trim();
        return value.length() > MAX_SUBTOPIC_NAME_LENGTH
                ? value.substring(0, MAX_SUBTOPIC_NAME_LENGTH)
                : value;
    }

    /**
     * Admin đang thao tác, để ghi {@code question_set.created_by} (NULL = hệ thống sinh).
     * Offline harness không có SecurityContext nên trả null thay vì chặn cả thao tác.
     */
    private Long currentAdminId() {
        try {
            return SecurityUtils.getCurrentUser(userRepository).getId();
        } catch (RuntimeException e) {
            log.debug("Không lấy được admin hiện tại: {}", e.getMessage());
            return null;
        }
    }

    private record StoredSet(QuestionSet set, List<Question> questions) {
    }
}
