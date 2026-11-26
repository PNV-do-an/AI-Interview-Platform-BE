package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.common.util.SkillKeys;
import com.aiinterview.platform.model.dto.request.GenerateProgramRequest;
import com.aiinterview.platform.model.dto.request.SubmitStudyAnswerRequest;
import com.aiinterview.platform.model.dto.response.AnswerEvaluationResponse;
import com.aiinterview.platform.model.dto.response.CvParseResponse;
import com.aiinterview.platform.model.dto.response.QuestionResponse;
import com.aiinterview.platform.model.dto.response.StudyProgramResponse;
import com.aiinterview.platform.model.dto.response.TopicResponse;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.entity.QuestionSet;
import com.aiinterview.platform.model.entity.StudyAnswer;
import com.aiinterview.platform.model.entity.StudyProgram;
import com.aiinterview.platform.model.entity.StudyTopic;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.entity.UserCv;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.ProgramStatus;
import com.aiinterview.platform.model.enums.ProgramType;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.model.repository.QuestionRepository;
import com.aiinterview.platform.model.repository.QuestionSetRepository;
import com.aiinterview.platform.model.repository.StudyAnswerRepository;
import com.aiinterview.platform.model.repository.StudyProgramRepository;
import com.aiinterview.platform.model.repository.StudyTopicRepository;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.service.interview.AIQuestionService;
import com.aiinterview.platform.service.interview.AcquireResult;
import com.aiinterview.platform.service.document.CvService;
import com.aiinterview.platform.service.interview.QuestionPoolService;
import com.aiinterview.platform.service.interview.StudyProgramService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class StudyProgramServiceImpl implements StudyProgramService {

    /** Trần số topic của một program (spec §7.10: 1–5 skill). */
    private static final int MAX_SKILLS_PER_PROGRAM = 5;

    private final UserCvRepository userCvRepository;
    private final StudyProgramRepository programRepository;
    private final StudyTopicRepository topicRepository;
    private final QuestionRepository questionRepository;
    private final QuestionSetRepository questionSetRepository;
    private final StudyAnswerRepository studyAnswerRepository;
    private final CvService cvService;
    private final AIQuestionService aiQuestionService;
    private final QuestionPoolService questionPoolService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    @Value("${study.questions-per-topic:10}")
    private int questionsPerTopic;

    @Value("${study.question-language:en}")
    private String questionLanguage;

    /**
     * Sinh program theo đúng skill user chọn (§7.10).
     *
     * <p>KHÔNG bọc cả phương thức trong transaction: gọi AI sinh bộ có thể mất vài chục giây,
     * giữ TX lúc đó sẽ khoá row và giữ connection vô ích. Chỉ 2 mốc ghi dữ liệu đi qua
     * {@link TransactionTemplate}: (1) program shell, (2) topic + bản copy câu.</p>
     */
    @Override
    public StudyProgramResponse generateProgram(User user, GenerateProgramRequest request) {
        UserCv cv = userCvRepository.findByUserId(user.getId())
                .orElseThrow(() -> new BadRequestException(
                        "Chưa có CV. Hãy upload hoặc phân tích CV trước khi tạo chương trình ôn tập"));

        CvParseResponse cvData = cvService.getCv(user.getId());
        String position = resolvePosition(request, cvData);
        List<SkillPlan> plans = resolveSkillPlans(request.getSkills());
        int perTopic = resolveQuestionsPerTopic(request);

        ProgramType programType = request.getProgramType() == null ? ProgramType.STUDY : request.getProgramType();

        StudyProgram program = transactionTemplate.execute(status -> programRepository.save(StudyProgram.builder()
                .user(user)
                .cv(cv)
                .title("Ôn tập - " + position)
                .description("Chương trình ôn tập cá nhân hóa cho vị trí " + position)
                .programType(programType)
                .targetPosition(position)
                .difficultyLevel(DifficultyLevel.MIXED)
                .status(ProgramStatus.ACTIVE)
                .totalTopics(0)
                .completedTopics(0)
                .build()));
        if (program == null) {
            throw new IllegalStateException("Không ghi được chương trình ôn tập");
        }

        int order = 1;
        for (SkillPlan plan : plans) {
            createTopic(user, program, plan, order++, perTopic, position);
        }

        program.setTotalTopics(plans.size());
        return toProgramResponse(programRepository.save(program));
    }

    /** Cấp câu cho một skill rồi ghi topic + bản copy trong một TX ngắn (§7.2 mốc 3). */
    private StudyTopic createTopic(User user, StudyProgram program, SkillPlan plan, int order,
                                   int perTopic, String position) {
        // Mốc 1 + 2: chọn câu trong cell, chỉ gọi AI khi cell còn chỗ — KHÔNG giữ TX ở bước này.
        AcquireResult acquired = questionPoolService.acquire(
                position, plan.skillName(), plan.difficulty(),
                QuestionType.ESSAY, questionLanguage, perTopic, user.getId());

        QuestionSet set = acquired.setId() == null
                ? null
                : questionSetRepository.findById(acquired.setId()).orElse(null);

        StudyTopic topic = transactionTemplate.execute(status -> {
            StudyTopic saved = topicRepository.save(StudyTopic.builder()
                    .program(program)
                    .set(set)
                    .title(topicTitle(plan, set))
                    .description(topicDescription(plan, set))
                    .topicOrder(order)
                    .difficulty(plan.difficulty())
                    .skillTag(plan.skillName())
                    .totalQuestions(acquired.served())
                    .completedQuestions(0)
                    .build());
            for (Question question : acquired.questions()) {
                question.setTopic(saved);
            }
            questionRepository.saveAll(acquired.questions());
            return saved;
        });
        if (topic == null) {
            throw new IllegalStateException("Không ghi được topic cho kỹ năng " + plan.skillName());
        }
        if (acquired.served() < acquired.requested()) {
            log.warn("Topic '{}' chỉ cấp {}/{} câu — cell đã đạt trần, admin cần bù bộ (§7.4)",
                    plan.skillName(), acquired.served(), acquired.requested());
        }
        return topic;
    }

    // Tiêu đề topic ghép skill user chọn với theme của bộ vừa cấp (spec §7.10).
    private String topicTitle(SkillPlan plan, QuestionSet set) {
        String theme = set == null || set.getTheme() == null || set.getTheme().isBlank() ? null : set.getTheme().trim();
        return theme == null ? plan.skillName() : plan.skillName() + " · " + theme;
    }

    private String topicDescription(SkillPlan plan, QuestionSet set) {
        String theme = set == null || set.getTheme() == null || set.getTheme().isBlank() ? null : set.getTheme().trim();
        String base = "Luyện tập kỹ năng " + plan.skillName() + " với các câu hỏi phỏng vấn thực tế";
        return theme == null ? base : base + " — chủ đề: " + theme;
    }

    @Override
    @Transactional(readOnly = true)
    public List<StudyProgramResponse> getUserPrograms(Long userId) {
        return programRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(this::toProgramResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public StudyProgramResponse getProgramDetail(Long userId, Long programId) {
        StudyProgram program = findOwnedProgram(userId, programId);
        return toProgramResponse(program);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TopicResponse> getProgramTopics(Long userId, Long programId) {
        findOwnedProgram(userId, programId);
        return topicRepository.findByProgramIdOrderByTopicOrderAsc(programId).stream()
                .map(this::toTopicResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<QuestionResponse> getTopicQuestions(Long userId, Long topicId, Pageable pageable) {
        StudyTopic topic = findOwnedTopic(userId, topicId);
        return questionRepository.findByTopicId(topic.getId(), pageable)
                .map(this::toQuestionResponse);
    }

    @Override
    @Transactional
    public AnswerEvaluationResponse submitStudyAnswer(Long userId, Long topicId, SubmitStudyAnswerRequest request) {
        StudyTopic topic = findOwnedTopic(userId, topicId);

        Question question = questionRepository.findByIdAndTopicId(request.getQuestionId(), topicId)
                .orElseThrow(() -> new ResourceNotFoundException("Câu hỏi không tồn tại trong topic này"));

        AnswerEvaluationResponse evaluation = aiQuestionService.evaluateAnswer(
                question.getQuestionText(), question.getCorrectAnswer(),
                question.getExplanation(), request.getAnswer());

        recordAnswer(topic, question, request.getAnswer(), evaluation);
        updateProgress(topic);
        return evaluation;
    }

    private void recordAnswer(StudyTopic topic, Question question, String answer,
                              AnswerEvaluationResponse evaluation) {
        StudyAnswer answerLog = studyAnswerRepository
                .findByTopicIdAndQuestionId(topic.getId(), question.getId())
                .orElseGet(() -> StudyAnswer.builder()
                        .topic(topic)
                        .question(question)
                        .user(topic.getProgram().getUser())
                        .poolQuestionId(question.getPoolQuestionId())
                        .attemptCount(0)
                        .build());
        answerLog.setAnswer(answer);
        answerLog.setScore(evaluation.getScore());
        answerLog.setIsCorrect(evaluation.getIsCorrect());
        answerLog.setAttemptCount((answerLog.getAttemptCount() == null ? 0 : answerLog.getAttemptCount()) + 1);
        answerLog.setSubmittedAt(LocalDateTime.now());
        studyAnswerRepository.save(answerLog);
    }

    private StudyProgram findOwnedProgram(Long userId, Long programId) {
        return programRepository.findByIdAndUserId(programId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Chương trình ôn tập không tồn tại"));
    }

    private StudyTopic findOwnedTopic(Long userId, Long topicId) {
        StudyTopic topic = topicRepository.findById(topicId)
                .orElseThrow(() -> new ResourceNotFoundException("Topic không tồn tại"));
        if (!topic.getProgram().getUser().getId().equals(userId)) {
            throw new ResourceNotFoundException("Topic không tồn tại");
        }
        return topic;
    }

    private void updateProgress(StudyTopic topic) {
        int total = topic.getTotalQuestions() == null ? 0 : topic.getTotalQuestions();
        long done = studyAnswerRepository.countByTopicId(topic.getId());
        topic.setCompletedQuestions((int) Math.min(done, total));
        topicRepository.save(topic);

        StudyProgram program = topic.getProgram();
        int completedTopics = 0;
        List<StudyTopic> allTopics = topicRepository.findByProgramIdOrderByTopicOrderAsc(program.getId());
        for (StudyTopic t : allTopics) {
            int tTotal = t.getTotalQuestions() == null ? 0 : t.getTotalQuestions();
            int tDone = t.getCompletedQuestions() == null ? 0 : t.getCompletedQuestions();
            if (tTotal > 0 && tDone >= tTotal) {
                completedTopics++;
            }
        }
        program.setCompletedTopics(Math.min(completedTopics, program.getTotalTopics()));
        if (program.getTotalTopics() > 0
                && completedTopics >= program.getTotalTopics()
                && program.getStatus() != ProgramStatus.COMPLETED) {
            program.setStatus(ProgramStatus.COMPLETED);
            program.setCompletedAt(LocalDateTime.now());
        }
        programRepository.save(program);
    }

    private String resolvePosition(GenerateProgramRequest request, CvParseResponse cvData) {
        if (request.getTargetPosition() != null && !request.getTargetPosition().isBlank()) {
            return request.getTargetPosition().trim();
        }
        if (cvData.getTargetPosition() != null && !cvData.getTargetPosition().isBlank()) {
            return cvData.getTargetPosition().trim();
        }
        if (cvData.getSuggestedPositions() != null && !cvData.getSuggestedPositions().isEmpty()) {
            return cvData.getSuggestedPositions().get(0);
        }
        throw new BadRequestException(
                "Chưa xác định được vị trí mục tiêu. Hãy chọn vị trí qua PUT /api/v1/cv/position");
    }

    private int resolveQuestionsPerTopic(GenerateProgramRequest request) {
        int value = request.getQuestionsPerTopic() == null
                ? questionsPerTopic : request.getQuestionsPerTopic();
        return Math.max(1, Math.min(50, value));
    }

    /**
     * Chuẩn hóa danh sách skill user chọn (spec §7.10): bắt buộc, 1–5 skill sau khi gộp,
     * skill trùng sau normalize gộp lại và giữ độ khó cao hơn.
     */
    private List<SkillPlan> resolveSkillPlans(List<GenerateProgramRequest.SkillSelection> skills) {
        if (skills == null || skills.isEmpty()) {
            throw new BadRequestException("Hãy chọn ít nhất 1 kỹ năng muốn luyện tập");
        }
        Map<String, SkillPlan> merged = new LinkedHashMap<>();
        for (GenerateProgramRequest.SkillSelection selection : skills) {
            if (selection == null || selection.getSkillName() == null || selection.getSkillName().isBlank()) {
                continue;
            }
            String skillName = selection.getSkillName().trim();
            // Phải trùng hàm với QuestionPoolService.acquire, nếu lệch thì tra sai cell (§7.10).
            String skillKey = SkillKeys.normalize(skillName);
            if (skillKey.isEmpty()) {
                continue;
            }
            DifficultyLevel difficulty = selection.getDifficulty() == null
                    ? DifficultyLevel.INTERMEDIATE : selection.getDifficulty();
            merged.merge(skillKey, new SkillPlan(skillName, difficulty),
                    (current, candidate) -> new SkillPlan(current.skillName(),
                            higherDifficulty(current.difficulty(), candidate.difficulty())));
        }
        if (merged.isEmpty()) {
            throw new BadRequestException("Tên kỹ năng không hợp lệ");
        }
        if (merged.size() > MAX_SKILLS_PER_PROGRAM) {
            throw new BadRequestException("Chỉ chọn tối đa " + MAX_SKILLS_PER_PROGRAM + " kỹ năng");
        }
        return List.copyOf(merged.values());
    }

    private DifficultyLevel higherDifficulty(DifficultyLevel first, DifficultyLevel second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return first.ordinal() >= second.ordinal() ? first : second;
    }

    private StudyProgramResponse toProgramResponse(StudyProgram program) {
        return StudyProgramResponse.builder()
                .id(program.getId())
                .title(program.getTitle())
                .description(program.getDescription())
                .programType(program.getProgramType())
                .targetPosition(program.getTargetPosition())
                .difficultyLevel(program.getDifficultyLevel())
                .status(program.getStatus())
                .totalTopics(program.getTotalTopics())
                .completedTopics(program.getCompletedTopics())
                .createdAt(program.getCreatedAt())
                .completedAt(program.getCompletedAt())
                .build();
    }

    private TopicResponse toTopicResponse(StudyTopic topic) {
        return TopicResponse.builder()
                .id(topic.getId())
                .title(topic.getTitle())
                .description(topic.getDescription())
                .topicOrder(topic.getTopicOrder())
                .difficulty(topic.getDifficulty())
                .skillTag(topic.getSkillTag())
                .totalQuestions(topic.getTotalQuestions())
                .completedQuestions(topic.getCompletedQuestions())
                .build();
    }

    private QuestionResponse toQuestionResponse(Question question) {
        return QuestionResponse.builder()
                .id(question.getId())
                .skillTag(question.getSkillTag())
                .difficulty(question.getDifficulty())
                .questionType(question.getQuestionType())
                .questionText(question.getQuestionText())
                .options(parseOptions(question.getOptions()))
                .build();
    }

    private List<QuestionResponse.Option> parseOptions(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<QuestionResponse.Option>>() {
            });
        } catch (Exception e) {
            log.warn("Không parse được options của câu hỏi: {}", e.getMessage());
            return List.of();
        }
    }

    private record SkillPlan(String skillName, DifficultyLevel difficulty) {
    }
}