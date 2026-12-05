package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.common.util.SkillKeys;
import com.aiinterview.platform.model.dto.request.PrepareInterviewRequest;
import com.aiinterview.platform.model.dto.response.InterviewSeedPlanResponse;
import com.aiinterview.platform.model.entity.JobDescription;
import com.aiinterview.platform.model.entity.PositionCatalog;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.InterviewStyle;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
import com.aiinterview.platform.model.repository.PositionCatalogRepository;
import com.aiinterview.platform.service.interview.InterviewAcquisition;
import com.aiinterview.platform.service.interview.InterviewQuestionPlanner;
import com.aiinterview.platform.service.interview.InterviewSeedService;
import com.aiinterview.platform.service.interview.QuestionBankService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Ghép "chương trình phỏng vấn" từ JD: suy skill → chia quota câu → gom câu từ bank theo cell →
 * cắt theo quota archetype của style.
 *
 * <p>Không có {@code @Transactional} ở quanh cả luồng: bước sinh bộ bên trong bank gọi AI 3–10s,
 * bọc transaction sẽ giữ connection suốt thời gian đó (cùng lý do với study program).</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class InterviewSeedServiceImpl implements InterviewSeedService {

    private final JobDescriptionRepository jobRepository;
    private final PositionCatalogRepository positionCatalogRepository;
    private final QuestionBankService questionBankService;
    private final InterviewQuestionPlanner planner;

    @Value("${interview.question-language:en}")
    private String defaultLanguage;

    @Override
    public InterviewSeedPlanResponse prepare(Long userId, PrepareInterviewRequest request) {
        JobDescription job = jobRepository.findByIdAndDeletedAtIsNull(request.getJobId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tin tuyển dụng"));
        List<SkillRef> skills = resolveSkills(job);
        if (skills.isEmpty()) {
            throw new BadRequestException(
                    "Tin tuyển dụng chưa có kỹ năng yêu cầu và vị trí chưa có trong danh mục, chưa thể tạo câu hỏi phỏng vấn");
        }

        int total = request.getQuestionCount();
        int skillCount = Math.min(planner.skillCount(total), skills.size());
        List<Integer> quotas = planner.skillQuotas(total, skillCount);
        DifficultyLevel difficulty = planner.difficultyOf(job.getExperienceLevel(), job.getTitle());
        String language = isBlank(request.getLanguage()) ? defaultLanguage : request.getLanguage().trim();
        InterviewStyle style = request.getStyle() == null ? InterviewStyle.BALANCED : request.getStyle();

        List<Question> pool = new ArrayList<>();
        Set<Long> seenQuestionIds = new HashSet<>();
        List<Long> setIds = new ArrayList<>();
        for (int i = 0; i < skillCount; i++) {
            SkillRef skill = skills.get(i);
            InterviewAcquisition acquired = questionBankService.acquireForInterview(
                    skill.name(), difficulty, language, quotas.get(i));
            for (Long setId : acquired.setIds()) {
                if (!setIds.contains(setId)) {
                    setIds.add(setId);
                }
            }
            for (Question question : acquired.questions()) {
                // Bộ khác nhau có thể cùng câu gốc; loại trùng để buổi phỏng vấn không hỏi lại.
                if (question.getId() == null || seenQuestionIds.add(question.getId())) {
                    pool.add(question);
                }
            }
        }

        List<Question> seeds = planner.trim(pool, planner.archetypeQuota(total, style));
        if (seeds.isEmpty()) {
            throw new BadRequestException(
                    "Chưa có câu hỏi nào cho kỹ năng của tin tuyển dụng này, thử lại sau hoặc chọn JD khác");
        }
        log.info("interview prepare user={} job={} skills={} pool={} seeds={}/{} sets={}",
                userId, job.getId(), skillCount, pool.size(), seeds.size(), total, setIds);

        return InterviewSeedPlanResponse.builder()
                .jobId(job.getId())
                .jobTitle(job.getTitle())
                .position(job.getPosition())
                .style(style)
                .difficulty(difficulty)
                .requested(total)
                .served(seeds.size())
                .questions(seeds.stream().map(this::toSeed).toList())
                .build();
    }

    private InterviewSeedPlanResponse.Seed toSeed(Question question) {
        return InterviewSeedPlanResponse.Seed.builder()
                .skillName(question.getSkillTag())
                .skillKey(question.getSkillKey())
                .questionText(question.getQuestionText())
                .archetype(question.getArchetype())
                .questionId(question.getId())
                // Chỉ đọc id của proxy; set đã detached sau khi repository đóng transaction.
                .setId(question.getSet() == null ? null : question.getSet().getId())
                .build();
    }

    /**
     * Skill của buổi phỏng vấn: {@code requiredSkills} của JD trước, JD chưa khai thì
     * match {@code job.position} với catalog vị trí. Không suy từ CV/study_topic.
     */
    private List<SkillRef> resolveSkills(JobDescription job) {
        Map<String, SkillRef> skills = new LinkedHashMap<>();
        for (String raw : splitSkills(job.getRequiredSkills())) {
            addSkill(skills, raw);
        }
        if (skills.isEmpty()) {
            matchCatalog(job.getPosition())
                    .ifPresent(position -> position.getRequiredSkills()
                            .forEach(required -> addSkill(skills, required.getSkillName())));
        }
        return List.copyOf(skills.values());
    }

    private void addSkill(Map<String, SkillRef> skills, String raw) {
        String name = raw == null ? "" : raw.trim();
        String key = SkillKeys.normalize(name);
        if (!key.isEmpty()) {
            skills.putIfAbsent(key, new SkillRef(name, key));
        }
    }

    // JD lưu kỹ năng dạng chuỗi ngăn cách; chấp nhận cả dấu phẩy, chấm phẩy và gạch đứng.
    private List<String> splitSkills(String raw) {
        if (isBlank(raw)) {
            return List.of();
        }
        return Arrays.stream(raw.split("[,;|]"))
                .map(String::trim)
                .filter(skill -> !skill.isEmpty())
                .toList();
    }

    /** So khớp vị trí JD với catalog: ưu tiên trùng title/slug, sau đó mới so khớp chứa nhau. */
    private Optional<PositionCatalog> matchCatalog(String position) {
        String key = SkillKeys.normalize(position);
        if (key.isEmpty()) {
            return Optional.empty();
        }
        List<PositionCatalog> active = positionCatalogRepository.findActiveWithSkills();
        Optional<PositionCatalog> exact = active.stream()
                .filter(candidate -> key.equals(SkillKeys.normalize(candidate.getTitle()))
                        || key.equals(SkillKeys.normalize(candidate.getSlug())))
                .findFirst();
        if (exact.isPresent()) {
            return exact;
        }
        return active.stream()
                .filter(candidate -> {
                    String title = SkillKeys.normalize(candidate.getTitle());
                    return !title.isEmpty() && (title.contains(key) || key.contains(title));
                })
                .findFirst();
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private record SkillRef(String name, String key) {
    }
}
