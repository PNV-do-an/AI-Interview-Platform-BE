package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.model.dto.AiProgramSummary;
import com.aiinterview.platform.model.dto.ProgramAnswerSample;
import com.aiinterview.platform.model.dto.response.ProgramSummaryResponse;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.entity.StudyAnswer;
import com.aiinterview.platform.model.entity.StudyProgram;
import com.aiinterview.platform.model.entity.StudyTopic;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import com.aiinterview.platform.model.repository.QuestionRepository;
import com.aiinterview.platform.model.repository.StudyAnswerRepository;
import com.aiinterview.platform.model.repository.StudyProgramRepository;
import com.aiinterview.platform.model.repository.StudyTopicRepository;
import com.aiinterview.platform.service.interview.AIQuestionService;
import com.aiinterview.platform.service.interview.ProgramSummaryService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Nhận xét tổng của một program (spec 2026-11-24 §13.3, §13.5, §13.6).
 *
 * <p>Hai tầng rõ ràng: {@code stats} tính từ DB nên luôn đúng; {@code aiSummary} là diễn giải,
 * chỉ gọi AI khi dữ liệu thay đổi so với {@code ai_summary_at} và đã có ít nhất 3 câu trả lời.
 * Lần gọi AI nằm ngoài transaction — TX chỉ dùng để đọc dữ liệu và ghi cache.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProgramSummaryServiceImpl implements ProgramSummaryService {

    /** Dưới ngưỡng này AI không có gì để nhận xét (spec §13.5). */
    private static final int MIN_ANSWERS_FOR_AI = 3;

    private final StudyProgramRepository programRepository;
    private final StudyTopicRepository topicRepository;
    private final StudyAnswerRepository studyAnswerRepository;
    private final QuestionRepository questionRepository;
    private final AIQuestionService aiQuestionService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    @Override
    public ProgramSummaryResponse getSummary(Long userId, Long programId) {
        // TX ngắn: đọc + tính số liệu. Không gọi AI trong TX.
        Snapshot snapshot = transactionTemplate.execute(status -> load(userId, programId));
        if (snapshot == null) {
            throw new IllegalStateException("Không đọc được dữ liệu chương trình " + programId);
        }

        if (snapshot.stats().getAnswered() < MIN_ANSWERS_FOR_AI) {
            return response(programId, snapshot.stats(), null,
                    "Cần trả lời ít nhất " + MIN_ANSWERS_FOR_AI + " câu để có nhận xét tổng");
        }

        boolean stale = snapshot.aiSummaryAt() == null
                || (snapshot.latestSubmittedAt() != null && snapshot.latestSubmittedAt().isAfter(snapshot.aiSummaryAt()));
        if (!stale) {
            ProgramSummaryResponse.AiSummary cached = readCache(snapshot.aiSummaryJson(), snapshot.aiSummaryAt());
            if (cached != null) {
                return response(programId, snapshot.stats(), cached, null);
            }
        }

        try {
            AiProgramSummary summary = aiQuestionService.evaluateProgramProgress(snapshot.samples());
            LocalDateTime generatedAt = LocalDateTime.now();
            cache(programId, summary, generatedAt);
            return response(programId, snapshot.stats(), toResponse(summary, generatedAt), null);
        } catch (RuntimeException e) {
            // Số liệu vẫn trả được — không để lỗi AI làm hỏng cả màn summary.
            log.warn("Không sinh được nhận xét tổng cho program {}: {}", programId, e.getMessage());
            return response(programId, snapshot.stats(), null, "Chưa sinh được nhận xét tổng, thử lại sau");
        }
    }

    private Snapshot load(Long userId, Long programId) {
        StudyProgram program = programRepository.findByIdAndUserId(programId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Chương trình ôn tập không tồn tại"));

        List<StudyTopic> topics = topicRepository.findByProgramIdOrderByTopicOrderAsc(programId);
        int totalQuestions = topics.stream()
                .mapToInt(topic -> topic.getTotalQuestions() == null ? 0 : topic.getTotalQuestions())
                .sum();
        List<Long> topicIds = topics.stream().map(StudyTopic::getId).toList();
        List<StudyAnswer> answers = topicIds.isEmpty()
                ? List.of()
                : studyAnswerRepository.findByTopicIdInOrderBySubmittedAtAsc(topicIds);

        Map<Long, String> subtopicByPoolId = subtopicKeys(answers);
        Map<String, ScoreAccumulator> bySkill = new LinkedHashMap<>();
        Map<QuestionArchetype, ScoreAccumulator> byArchetype = new LinkedHashMap<>();
        List<ProgramAnswerSample> samples = new ArrayList<>(answers.size());
        LocalDateTime latestSubmittedAt = null;
        for (StudyAnswer answer : answers) {
            Question question = answer.getQuestion();
            String skill = question == null ? null : question.getSkillTag();
            QuestionArchetype archetype = question == null ? null : question.getArchetype();
            bySkill.computeIfAbsent(skill == null ? "unknown" : skill, key -> new ScoreAccumulator())
                    .add(answer.getScore());
            if (archetype != null) {
                byArchetype.computeIfAbsent(archetype, key -> new ScoreAccumulator()).add(answer.getScore());
            }
            if (answer.getSubmittedAt() != null
                    && (latestSubmittedAt == null || answer.getSubmittedAt().isAfter(latestSubmittedAt))) {
                latestSubmittedAt = answer.getSubmittedAt();
            }
            samples.add(new ProgramAnswerSample(skill,
                    subtopicByPoolId.get(answer.getPoolQuestionId()), archetype, answer.getScore()));
        }

        List<ProgramSummaryResponse.SkillStat> skillStats = bySkill.entrySet().stream()
                .map(entry -> ProgramSummaryResponse.SkillStat.builder()
                        .skillName(entry.getKey())
                        .answered(entry.getValue().count())
                        .avgScore(entry.getValue().average())
                        .build())
                .toList();
        List<ProgramSummaryResponse.ArchetypeStat> archetypeStats = byArchetype.entrySet().stream()
                .map(entry -> ProgramSummaryResponse.ArchetypeStat.builder()
                        .archetype(entry.getKey())
                        .answered(entry.getValue().count())
                        .avgScore(entry.getValue().average())
                        .build())
                .toList();

        ProgramSummaryResponse.Stats stats = ProgramSummaryResponse.Stats.builder()
                .totalQuestions(totalQuestions)
                .answered(answers.size())
                .avgScore(average(answers))
                .bySkill(skillStats)
                .byArchetype(archetypeStats)
                .build();
        return new Snapshot(stats, samples, latestSubmittedAt, program.getAiSummary(), program.getAiSummaryAt());
    }

    /** Subtopic của câu gốc: bản copy trong topic không giữ set_id nên phải tra qua pool_question_id. */
    private Map<Long, String> subtopicKeys(List<StudyAnswer> answers) {
        List<Long> poolIds = answers.stream()
                .map(StudyAnswer::getPoolQuestionId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (poolIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> keys = new LinkedHashMap<>();
        for (QuestionRepository.QuestionSubtopicProjection row : questionRepository.findSubtopicKeysByIds(poolIds)) {
            if (row.getSubtopicKey() != null) {
                keys.put(row.getQuestionId(), row.getSubtopicKey());
            }
        }
        return keys;
    }

    private Double average(List<StudyAnswer> answers) {
        if (answers.isEmpty()) {
            return null;
        }
        double sum = 0;
        for (StudyAnswer answer : answers) {
            sum += answer.getScore() == null ? 0 : answer.getScore();
        }
        return round(sum / answers.size());
    }

    private void cache(Long programId, AiProgramSummary summary, LocalDateTime generatedAt) {
        String json;
        try {
            json = objectMapper.writeValueAsString(summary);
        } catch (Exception e) {
            log.warn("Không serialize được ai_summary của program {}: {}", programId, e.getMessage());
            return;
        }
        transactionTemplate.executeWithoutResult(status -> programRepository.findById(programId).ifPresent(program -> {
            program.setAiSummary(json);
            program.setAiSummaryAt(generatedAt);
            programRepository.save(program);
        }));
    }

    private ProgramSummaryResponse.AiSummary readCache(String json, LocalDateTime generatedAt) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            // Đọc bằng JsonNode thay vì map thẳng vào record: cache cũ có thể do bản trước ghi
            // (snake_case) và lỗi format chỉ nên khiến gọi lại AI, không làm hỏng cả màn summary.
            JsonNode node = objectMapper.readTree(json);
            JsonNode steps = node.has("nextSteps") ? node.path("nextSteps") : node.path("next_steps");
            return toResponse(new AiProgramSummary(
                    node.path("level").asText("INTERMEDIATE"),
                    textList(node.path("strengths")),
                    textList(node.path("gaps")),
                    nextSteps(steps)), generatedAt);
        } catch (Exception e) {
            log.warn("ai_summary cache không đọc được, sẽ gọi lại AI: {}", e.getMessage());
            return null;
        }
    }

    private List<String> textList(JsonNode node) {
        List<String> values = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                if (!item.asText("").isBlank()) {
                    values.add(item.asText().trim());
                }
            }
        }
        return values;
    }

    private List<AiProgramSummary.NextStep> nextSteps(JsonNode node) {
        List<AiProgramSummary.NextStep> steps = new ArrayList<>();
        if (!node.isArray()) {
            return steps;
        }
        for (JsonNode item : node) {
            String skill = item.path("skill").asText(item.path("skillName").asText("")).trim();
            if (skill.isEmpty()) {
                continue;
            }
            steps.add(new AiProgramSummary.NextStep(skill,
                    emptyToNull(item.path("subtopic").asText(item.path("subtopicKey").asText(""))),
                    emptyToNull(item.path("reason").asText(""))));
        }
        return steps;
    }

    private String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private ProgramSummaryResponse.AiSummary toResponse(AiProgramSummary summary, LocalDateTime generatedAt) {
        List<ProgramSummaryResponse.NextStep> nextSteps = summary.nextSteps().stream()
                .map(step -> ProgramSummaryResponse.NextStep.builder()
                        .skillName(step.skillName())
                        .subtopicKey(step.subtopicKey())
                        .reason(step.reason())
                        .build())
                .toList();
        return ProgramSummaryResponse.AiSummary.builder()
                .level(summary.level())
                .strengths(summary.strengths())
                .gaps(summary.gaps())
                .nextSteps(new ArrayList<>(nextSteps))
                .generatedAt(generatedAt)
                .build();
    }

    private ProgramSummaryResponse response(Long programId, ProgramSummaryResponse.Stats stats,
                                            ProgramSummaryResponse.AiSummary aiSummary, String message) {
        return ProgramSummaryResponse.builder()
                .programId(programId)
                .stats(stats)
                .aiSummary(aiSummary)
                .message(message)
                .build();
    }

    private static Double round(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private record Snapshot(ProgramSummaryResponse.Stats stats, List<ProgramAnswerSample> samples,
                            LocalDateTime latestSubmittedAt, String aiSummaryJson, LocalDateTime aiSummaryAt) {
    }

    private static final class ScoreAccumulator {

        private long count;
        private double sum;

        void add(Double score) {
            count++;
            sum += score == null ? 0 : score;
        }

        long count() {
            return count;
        }

        Double average() {
            return count == 0 ? null : round(sum / count);
        }
    }
}
