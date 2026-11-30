package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.common.exception.AIServiceException;
import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.util.QuestionContentKey;
import com.aiinterview.platform.common.util.SkillKeys;
import com.aiinterview.platform.model.dto.PendingSet;
import com.aiinterview.platform.model.dto.SetGeneration;
import com.aiinterview.platform.model.dto.SetGenerationContext;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.entity.QuestionSet;
import com.aiinterview.platform.model.entity.SkillSubtopic;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import com.aiinterview.platform.model.enums.QuestionReviewStatus;
import com.aiinterview.platform.model.enums.SubtopicSource;
import com.aiinterview.platform.model.enums.SubtopicStatus;
import com.aiinterview.platform.model.repository.QuestionSetRepository;
import com.aiinterview.platform.model.repository.SkillSubtopicRepository;
import com.aiinterview.platform.service.interview.AIQuestionService;
import com.aiinterview.platform.service.interview.QuestionSetService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Dựng một bộ câu hỏi mới từ kết quả AI (spec 2026-11-24 §6, §7.3.1, §4.6).
 *
 * <p>Không có {@code @Transactional}: gọi AI nằm ngoài transaction, object trả về chưa persist.
 * Caller chịu trách nhiệm ghi subtopic → set → câu trong một transaction ngắn.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class QuestionSetServiceImpl implements QuestionSetService {

    // Bằng độ dài cột question_set.set_name
    private static final int MAX_SET_NAME_LENGTH = 120;

    private final AIQuestionService aiQuestionService;
    private final QuestionSetRepository questionSetRepository;
    private final SkillSubtopicRepository skillSubtopicRepository;
    private final ObjectMapper objectMapper;

    @Value("${study.question-set.sets-per-subtopic:1}")
    private int setsPerSubtopic;

    @Override
    public PendingSet generate(SetGenerationContext ctx) {
        List<SkillSubtopic> adminSubtopics = activeAdminSubtopics(ctx.skillKey());
        SkillSubtopic requested = requestedSubtopic(ctx);
        // User chọn subtopic thì chỉ subtopic đó là ứng viên; ngược lại AI chọn trong taxonomy admin.
        List<SkillSubtopic> candidates = requested == null ? adminSubtopics : List.of(requested);
        List<String> freeSlots = subtopicsUnderQuota(candidates, ctx.difficulty());
        if (requested != null && freeSlots.isEmpty()) {
            throw new BadRequestException("Subtopic '" + requested.getSubtopicKey() + "' đã đủ "
                    + setsPerSubtopic + " bộ cho độ khó " + ctx.difficulty() + ". Hãy chọn subtopic khác");
        }

        // Chỉ gửi danh sách ràng buộc khi biết subtopic đích: lúc đó AI không được tự đặt
        // nhãn mới (spec §7.3.1 bước 1).
        SetGeneration generation = aiQuestionService.generateSet(ctx.withConstraintConcepts(freeSlots));

        SkillSubtopic subtopic = requested != null ? requested
                : resolveSubtopic(ctx.skillKey(), generation.concept(), adminSubtopics, freeSlots,
                        ctx.difficulty());
        QuestionSet set = buildSet(ctx, generation.theme(), subtopic);
        List<Question> questions = buildQuestions(ctx, set, generation);

        if (questions.size() < ctx.targetSize()) {
            log.warn("Bộ '{}' chỉ có {} câu hợp lệ trên {} câu yêu cầu — không sinh lại, không chặn user",
                    set.getSetName(), questions.size(), ctx.targetSize());
        }
        warnOnQuotaMismatch(set.getSetName(), ctx.archetypeQuota(), questions);
        if (ctx.existingThemes().contains(generation.theme())) {
            // Trùng theme chỉ là tín hiệu chất lượng; chặn ở đây sẽ biến một lần AI lệch thành lỗi 500.
            log.warn("Bộ '{}' dùng lại theme đã có trong cell: {}", set.getSetName(), generation.theme());
        }
        return new PendingSet(set, questions);
    }

    /**
     * Subtopic ACTIVE do admin khai báo của skill — nguồn ràng buộc duy nhất cho AI (spec §4.8).
     * Label AI tự đặt trước đó không ràng buộc, nếu không AI sẽ bị khoá vĩnh viễn vào nhãn đầu tiên.
     */
    private List<SkillSubtopic> activeAdminSubtopics(String skillKey) {
        return skillSubtopicRepository
                .findBySkillKeyAndStatusOrderBySortOrderAscIdAsc(skillKey, SubtopicStatus.ACTIVE)
                .stream()
                .filter(subtopic -> subtopic.getSource() == SubtopicSource.ADMIN)
                .toList();
    }

    /** Subtopic admin chưa đủ {@code sets-per-subtopic} bộ **trong cùng độ khó** — ứng viên AI được chọn. */
    private List<String> subtopicsUnderQuota(List<SkillSubtopic> adminSubtopics, DifficultyLevel difficulty) {
        return adminSubtopics.stream()
                .filter(subtopic -> questionSetRepository.countBySubtopicIdAndDifficulty(
                        subtopic.getId(), difficulty) < setsPerSubtopic)
                .map(SkillSubtopic::getSubtopicKey)
                .toList();
    }

    /**
     * Subtopic user chỉ định khi tự tạo bộ. Không có trong taxonomy của skill, hoặc đã ngừng dùng
     * thì trả 400 — không tự tạo nhãn mới, vì đó là đường sinh ra cell phân mảnh.
     */
    private SkillSubtopic requestedSubtopic(SetGenerationContext ctx) {
        String raw = ctx.requestedSubtopicKey();
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String subtopicKey = SkillKeys.normalize(raw);
        SkillSubtopic subtopic = skillSubtopicRepository
                .findBySkillKeyAndSubtopicKey(ctx.skillKey(), subtopicKey)
                .orElseThrow(() -> new BadRequestException(
                        "Kỹ năng này không có subtopic '" + raw + "'"));
        if (subtopic.getStatus() != SubtopicStatus.ACTIVE) {
            throw new BadRequestException("Subtopic '" + raw + "' đã ngừng sử dụng");
        }
        return subtopic;
    }

    /**
     * Chọn subtopic đích theo §7.3.1 bước 1–3.
     *
     * <p>Skill đã có taxonomy admin thì luôn dùng lại một row admin (không tạo nhãn mới); hết
     * quota thì gắn vào subtopic ít bộ nhất để vẫn tăng độ sâu. Skill chưa có thì normalize
     * nhãn AI, trùng key đã có thì tái dùng row, chưa có mới tạo row AI_SUGGESTED (chưa persist).</p>
     */
    private SkillSubtopic resolveSubtopic(String skillKey, String aiConcept,
                                          List<SkillSubtopic> adminSubtopics, List<String> freeSlots,
                                          DifficultyLevel difficulty) {
        if (!adminSubtopics.isEmpty()) {
            return resolveAdminSubtopic(aiConcept, adminSubtopics, freeSlots, difficulty);
        }

        String conceptKey = SkillKeys.normalize(aiConcept);
        if (conceptKey.isEmpty()) {
            throw new AIServiceException("AI không trả về concept cho bộ câu hỏi mới");
        }
        return skillSubtopicRepository.findBySkillKeyAndSubtopicKey(skillKey, conceptKey)
                .orElseGet(() -> SkillSubtopic.builder()
                        .skillKey(skillKey)
                        .subtopicKey(conceptKey)
                        .subtopicName(displayName(aiConcept, conceptKey))
                        .source(SubtopicSource.AI_SUGGESTED)
                        .status(SubtopicStatus.ACTIVE)
                        .sortOrder(nextSortOrder(skillKey))
                        .build());
    }

    private SkillSubtopic resolveAdminSubtopic(String aiConcept, List<SkillSubtopic> adminSubtopics,
                                               List<String> freeSlots, DifficultyLevel difficulty) {
        String conceptKey = SkillKeys.normalize(aiConcept);
        Optional<SkillSubtopic> chosen = adminSubtopics.stream()
                .filter(subtopic -> freeSlots.isEmpty() || freeSlots.contains(subtopic.getSubtopicKey()))
                .filter(subtopic -> subtopic.getSubtopicKey().equals(conceptKey))
                .findFirst();
        if (chosen.isPresent()) {
            return chosen.get();
        }

        if (!freeSlots.isEmpty()) {
            // AI lệch danh sách ràng buộc: vẫn phải chọn một nhãn admin còn chỗ, không tạo nhãn mới.
            log.warn("AI trả concept '{}' không thuộc danh sách admin {} — dùng ứng viên đầu tiên",
                    conceptKey, freeSlots);
            return adminSubtopics.stream()
                    .filter(subtopic -> freeSlots.contains(subtopic.getSubtopicKey()))
                    .findFirst()
                    .orElseThrow(() -> new AIServiceException("Không còn subtopic admin khả dụng"));
        }

        // Mọi subtopic admin đã đủ bộ: sinh bộ theme tự do nhưng vẫn gắn vào subtopic ít bộ nhất.
        log.warn("Mọi subtopic admin của skill đã đủ {} bộ — gắn bộ mới vào subtopic ít bộ nhất", setsPerSubtopic);
        return adminSubtopics.stream()
                .min(Comparator.comparingLong((SkillSubtopic subtopic) ->
                                questionSetRepository.countBySubtopicIdAndDifficulty(
                                        subtopic.getId(), difficulty))
                        .thenComparing(SkillSubtopic::getSortOrder))
                .orElseThrow(() -> new AIServiceException("Không còn subtopic admin khả dụng"));
    }

    /** Tên hiển thị cho admin: giữ chữ AI trả, cắt về độ dài cột nếu cần. */
    private String displayName(String aiConcept, String fallback) {
        String value = aiConcept == null ? "" : aiConcept.trim();
        if (value.isEmpty()) {
            value = fallback;
        }
        return value.length() > 120 ? value.substring(0, 120) : value;
    }

    private int nextSortOrder(String skillKey) {
        return skillSubtopicRepository.findBySkillKeyOrderBySortOrderAscIdAsc(skillKey).size();
    }

    private QuestionSet buildSet(SetGenerationContext ctx, String theme, SkillSubtopic subtopic) {
        return QuestionSet.builder()
                .setName(allocateSetName(ctx))
                .scope(ctx.scope())
                .skillKey(ctx.skillKey())
                .skillName(ctx.skillName())
                .difficulty(ctx.difficulty())
                .questionType(ctx.type())
                .language(ctx.language())
                .theme(theme)
                .subtopic(subtopic)
                .archetypeQuota(serializeQuota(ctx.archetypeQuota()))
                .timesUsed(0)
                .build();
    }

    /**
     * {@code "<Level> <Skill> <n>"} với n = số bộ hiện có của cell + 1 (spec §4.6).
     *
     * <p>Unique index trên set_name là hàng rào thật khi hai request đua nhau; ở đây kiểm tra
     * trước để tránh phần lớn va chạm, trùng thì nhảy sang n+1 một lần.</p>
     */
    private String allocateSetName(SetGenerationContext ctx) {
        long seats = questionSetRepository.countBySkillKeyAndDifficultyAndQuestionTypeAndLanguage(
                ctx.skillKey(), ctx.difficulty(), ctx.type(), ctx.language());
        String candidate = formatSetName(ctx, seats + 1);
        if (questionSetRepository.findBySetName(candidate).isPresent()) {
            candidate = formatSetName(ctx, seats + 2);
        }
        return candidate;
    }

    private String formatSetName(SetGenerationContext ctx, long sequence) {
        String level = levelLabel(ctx.difficulty());
        String skill = ctx.skillName() == null || ctx.skillName().isBlank() ? ctx.skillKey() : ctx.skillName();
        String suffix = " " + sequence;
        int room = MAX_SET_NAME_LENGTH - level.length() - 1 - suffix.length();
        // Cắt phần tên skill chứ không cắt số thứ tự: cắt số sẽ tạo ra tên trùng bộ đã có.
        if (skill.length() > room) {
            skill = skill.substring(0, Math.max(1, room)).trim();
        }
        return level + " " + skill + suffix;
    }

    private String levelLabel(DifficultyLevel difficulty) {
        if (difficulty == null) {
            return "Mixed";
        }
        return switch (difficulty) {
            case BEGINNER -> "Basic";
            case INTERMEDIATE -> "Intermediate";
            case ADVANCED -> "Advanced";
            case MIXED -> "Mixed";
        };
    }

    /**
     * Dựng câu hỏi thuộc bộ. Câu trùng content_key trong cùng một bộ bị bỏ vì unique
     * (skill_key, content_key) sẽ làm cả lô insert fail — thà thiếu câu còn hơn mất cả bộ.
     */
    private List<Question> buildQuestions(SetGenerationContext ctx, QuestionSet set, SetGeneration generation) {
        List<Question> questions = new ArrayList<>();
        Set<String> seenContentKeys = new HashSet<>();
        for (SetGeneration.GeneratedQuestion generated : generation.questions()) {
            String text = generated.questionText() == null ? "" : generated.questionText().trim();
            if (text.isEmpty()) {
                continue;
            }
            String contentKey = QuestionContentKey.of(text);
            if (!seenContentKeys.add(contentKey)) {
                log.warn("Bỏ câu trùng nghĩa trong cùng bộ '{}': {}", set.getSetName(), text);
                continue;
            }
            DifficultyLevel difficulty = parseDifficulty(generated.difficulty(), ctx.difficulty());
            questions.add(Question.builder()
                    .set(set)
                    .skillTag(ctx.skillName() == null || ctx.skillName().isBlank() ? ctx.skillKey() : ctx.skillName())
                    .skillKey(ctx.skillKey())
                    .language(ctx.language())
                    .difficulty(difficulty)
                    .questionType(ctx.type())
                    .questionText(text)
                    .options(generated.options())
                    .correctAnswer(generated.correctAnswer())
                    .explanation(generated.explanation())
                    .aiGenerated(true)
                    .source("AI")
                    .fingerprint(SkillKeys.fingerprint(ctx.skillKey(), difficulty, ctx.type(), ctx.language(), text))
                    .archetype(QuestionArchetype.from(generated.archetype()))
                    .contentKey(contentKey)
                    .reviewStatus(QuestionReviewStatus.AUTO_APPROVED)
                    .timesUsed(0)
                    .build());
        }
        if (questions.isEmpty()) {
            throw new AIServiceException("Không có câu hỏi hợp lệ nào để lưu vào bộ");
        }
        return questions;
    }

    private DifficultyLevel parseDifficulty(String raw, DifficultyLevel fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return DifficultyLevel.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private void warnOnQuotaMismatch(String setName, Map<QuestionArchetype, Integer> quota, List<Question> questions) {
        Map<QuestionArchetype, Integer> actual = new LinkedHashMap<>();
        for (Question question : questions) {
            actual.merge(question.getArchetype(), 1, Integer::sum);
        }
        for (Map.Entry<QuestionArchetype, Integer> entry : quota.entrySet()) {
            int got = actual.getOrDefault(entry.getKey(), 0);
            if (got != entry.getValue()) {
                // Quota chỉ là ảnh chụp lúc sinh: lệch thì log để admin thấy, KHÔNG sinh lại
                // và KHÔNG chặn user (spec §6).
                log.warn("Bộ '{}' lệch quota archetype {}: cần {}, nhận {}", setName, entry.getKey(), entry.getValue(), got);
            }
        }
    }

    private String serializeQuota(Map<QuestionArchetype, Integer> quota) {
        try {
            return objectMapper.writeValueAsString(quota);
        } catch (JsonProcessingException e) {
            log.warn("Không serialize được archetype_quota: {}", e.getMessage());
            return "{}";
        }
    }
}
