package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.common.util.SkillKeys;
import com.aiinterview.platform.model.dto.request.GenerateProgramRequest;
import com.aiinterview.platform.model.dto.request.SubmitStudyAnswerRequest;
import com.aiinterview.platform.model.dto.response.AnswerEvaluationResponse;
import com.aiinterview.platform.model.dto.response.CvParseResponse;
import com.aiinterview.platform.model.dto.response.ProgramSummaryResponse;
import com.aiinterview.platform.model.dto.response.QuestionResponse;
import com.aiinterview.platform.model.dto.response.StudyHistoryItemResponse;
import com.aiinterview.platform.model.dto.response.StudyProgramResponse;
import com.aiinterview.platform.model.dto.response.StudyQuestionAnswerResponse;
import com.aiinterview.platform.model.dto.response.StudyTopicAnswersResponse;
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
import com.aiinterview.platform.service.interview.ProgramSummaryService;
import com.aiinterview.platform.service.interview.QuestionBankService;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class StudyProgramServiceImpl implements StudyProgramService {

    /** Trần số topic của một program (spec §7.10: 1–5 skill). */
    private static final int MAX_SKILLS_PER_PROGRAM = 1;

    private final UserCvRepository userCvRepository;
    private final StudyProgramRepository programRepository;
    private final StudyTopicRepository topicRepository;
    private final QuestionRepository questionRepository;
    private final QuestionSetRepository questionSetRepository;
    private final StudyAnswerRepository studyAnswerRepository;
    private final CvService cvService;
    private final AIQuestionService aiQuestionService;
    private final QuestionBankService questionBankService;
    private final ProgramSummaryService programSummaryService;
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
        String gapFocus = resolveGapFocus(request.getGapSkills());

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
            createTopic(user, program, plan, order++, perTopic, position, gapFocus);
        }

        program.setTotalTopics(plans.size());
        return toProgramResponse(programRepository.save(program));
    }

    /** Cấp câu cho một skill rồi ghi topic + bản copy trong một TX ngắn (§7.2 mốc 3). */
    private StudyTopic createTopic(User user, StudyProgram program, SkillPlan plan, int order,
                                   int perTopic, String position, String gapFocus) {
        // Mốc 1 + 2: chọn câu trong cell, chỉ gọi AI khi cell còn chỗ — KHÔNG giữ TX ở bước này.
        // User chọn bộ: cấp cả bộ đó (bỏ qua questionsPerTopic), không gọi AI, không bù bộ khác.
        AcquireResult acquired = plan.setId() == null
                ? gapFocus == null
                ? questionBankService.acquire(position, plan.skillName(), plan.difficulty(),
                        QuestionType.ESSAY, questionLanguage, perTopic, user.getId())
                : questionBankService.acquireWithFocus(position, plan.skillName(), plan.difficulty(),
                        QuestionType.ESSAY, questionLanguage, perTopic, gapFocus, user.getId())
                : questionBankService.acquireFromStudy(position, plan.skillName(), plan.difficulty(),
                        QuestionType.ESSAY, questionLanguage, plan.setId(), user.getId());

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

    /**
     * Chấm một câu (spec §13.2): MCQ chấm local, ESSAY gọi AI **ngoài** transaction,
     * chỉ TX ngắn đầu (kiểm tra quyền) và cuối (ghi log + tiến độ).
     */
    @Override
    public AnswerEvaluationResponse submitStudyAnswer(Long userId, Long topicId, SubmitStudyAnswerRequest request) {
        AnswerTarget target = transactionTemplate.execute(
                status -> loadAnswerTarget(userId, topicId, request.getQuestionId()));
        if (target == null) {
            throw new IllegalStateException("Không đọc được câu hỏi " + request.getQuestionId());
        }

        AnswerEvaluationResponse evaluation = target.questionType() == QuestionType.MCQ
                ? gradeMultipleChoice(target, request.getAnswer())
                : aiQuestionService.evaluateAnswer(target.questionText(), target.correctAnswer(),
                        target.explanation(), request.getAnswer());

        transactionTemplate.executeWithoutResult(status -> {
            StudyTopic topic = findOwnedTopic(userId, topicId);
            Question question = questionRepository.findByIdAndTopicId(target.questionId(), topicId)
                    .orElseThrow(() -> new ResourceNotFoundException("Câu hỏi không tồn tại trong topic này"));
            recordAnswer(topic, question, request.getAnswer(), evaluation);
            updateProgress(topic);
        });
        return evaluation;
    }

    private AnswerTarget loadAnswerTarget(Long userId, Long topicId, Long questionId) {
        findOwnedTopic(userId, topicId);
        Question question = questionRepository.findByIdAndTopicId(questionId, topicId)
                .orElseThrow(() -> new ResourceNotFoundException("Câu hỏi không tồn tại trong topic này"));
        return new AnswerTarget(question.getId(), question.getQuestionType(), question.getQuestionText(),
                question.getCorrectAnswer(), question.getExplanation());
    }

    /** MCQ chấm bằng {@code correct_answer} (key "A"), không gọi AI để tiết kiệm và không trễ. */
    private AnswerEvaluationResponse gradeMultipleChoice(AnswerTarget target, String answer) {
        String correct = target.correctAnswer() == null ? null : target.correctAnswer().trim();
        boolean correctChoice = correct != null && !correct.isEmpty()
                && correct.equalsIgnoreCase(answer == null ? "" : answer.trim());
        String feedback = correctChoice
                ? "Chính xác."
                : "Chưa đúng. Đáp án đúng là " + (correct == null || correct.isEmpty() ? "(chưa có)" : correct) + ".";
        return AnswerEvaluationResponse.builder()
                .score(correctChoice ? 10.0 : 0.0)
                .isCorrect(correctChoice)
                .feedback(feedback)
                .modelAnswer(correct)
                .explanation(target.explanation())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<StudyHistoryItemResponse> getHistory(Long userId, Pageable pageable) {
        Page<StudyProgram> page = programRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable);
        List<Long> programIds = page.getContent().stream().map(StudyProgram::getId).toList();
        if (programIds.isEmpty()) {
            return page.map(program -> historyItem(program, List.of(), null));
        }
        Map<Long, List<StudyTopic>> topicsByProgram = topicRepository
                .findByProgramIdInOrderByTopicOrderAsc(programIds).stream()
                .collect(Collectors.groupingBy(topic -> topic.getProgram().getId()));
        Map<Long, StudyAnswerRepository.ProgramScoreProjection> scoresByProgram = studyAnswerRepository
                .aggregateByProgramIds(programIds).stream()
                .collect(Collectors.toMap(StudyAnswerRepository.ProgramScoreProjection::getProgramId, score -> score));
        return page.map(program -> historyItem(program,
                topicsByProgram.getOrDefault(program.getId(), List.of()),
                scoresByProgram.get(program.getId())));
    }

    private StudyHistoryItemResponse historyItem(StudyProgram program, List<StudyTopic> topics,
                                                 StudyAnswerRepository.ProgramScoreProjection score) {
        int totalQuestions = topics.stream()
                .mapToInt(topic -> topic.getTotalQuestions() == null ? 0 : topic.getTotalQuestions())
                .sum();
        return StudyHistoryItemResponse.builder()
                .id(program.getId())
                .title(program.getTitle())
                .status(program.getStatus())
                .skillCount(topics.size())
                .totalQuestions(totalQuestions)
                .answered(score == null || score.getAnsweredCount() == null ? 0 : score.getAnsweredCount().intValue())
                .avgScore(score == null || score.getAverageScore() == null ? null : round(score.getAverageScore()))
                .createdAt(program.getCreatedAt())
                .completedAt(program.getCompletedAt())
                .build();
    }

    @Override
    public ProgramSummaryResponse getSummary(Long userId, Long programId) {
        return programSummaryService.getSummary(userId, programId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<StudyTopicAnswersResponse> getProgramAnswers(Long userId, Long programId, Long topicId) {
        findOwnedProgram(userId, programId);
        return topicRepository.findByProgramIdOrderByTopicOrderAsc(programId).stream()
                .filter(topic -> topicId == null || topicId.equals(topic.getId()))
                .map(this::toTopicAnswers)
                .toList();
    }

    private StudyTopicAnswersResponse toTopicAnswers(StudyTopic topic) {
        Map<Long, StudyAnswer> answersByQuestion = studyAnswerRepository
                .findByTopicIdOrderBySubmittedAtAsc(topic.getId()).stream()
                .collect(Collectors.toMap(answer -> answer.getQuestion().getId(), answer -> answer,
                        (first, second) -> second));
        QuestionSet set = topic.getSet();
        List<StudyQuestionAnswerResponse> questions = questionRepository.findByTopicId(topic.getId()).stream()
                .map(question -> toQuestionAnswer(question, answersByQuestion.get(question.getId())))
                .toList();
        return StudyTopicAnswersResponse.builder()
                .topicId(topic.getId())
                .title(topic.getTitle())
                .skillName(topic.getSkillTag())
                .difficulty(topic.getDifficulty())
                .setName(set == null ? null : set.getSetName())
                .theme(set == null ? null : set.getTheme())
                .questions(new ArrayList<>(questions))
                .build();
    }

    // Câu chưa trả lời vẫn có dòng trong log (§13.3): chỉ thiếu userAnswer/score.
    private StudyQuestionAnswerResponse toQuestionAnswer(Question question, StudyAnswer answer) {
        StudyQuestionAnswerResponse.StudyQuestionAnswerResponseBuilder builder = StudyQuestionAnswerResponse.builder()
                .questionId(question.getId())
                .questionText(question.getQuestionText())
                .archetype(question.getArchetype());
        if (answer == null) {
            return builder.build();
        }
        AnswerEvaluationResponse evaluation = parseEvaluation(answer.getAiEvaluation());
        builder.userAnswer(answer.getAnswer())
                .score(answer.getScore())
                .isCorrect(answer.getIsCorrect())
                .attemptCount(answer.getAttemptCount())
                .submittedAt(answer.getSubmittedAt());
        if (evaluation != null) {
            builder.feedback(evaluation.getFeedback())
                    .modelAnswer(evaluation.getModelAnswer())
                    .strengths(new ArrayList<>(evaluation.getStrengths()))
                    .improvements(new ArrayList<>(evaluation.getImprovements()));
        }
        return builder.build();
    }

    private AnswerEvaluationResponse parseEvaluation(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, AnswerEvaluationResponse.class);
        } catch (Exception e) {
            log.warn("ai_evaluation không đọc được, log chỉ còn điểm: {}", e.getMessage());
            return null;
        }
    }

    private static Double round(double value) {
        return Math.round(value * 10) / 10.0;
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
        // Giữ cả kết quả chấm dưới dạng JSON: chỉ lưu score thì feedback/modelAnswer bị mất (D21).
        answerLog.setAiEvaluation(serializeEvaluation(evaluation));
        answerLog.setGradedAt(LocalDateTime.now());
        studyAnswerRepository.save(answerLog);
    }

    private String serializeEvaluation(AnswerEvaluationResponse evaluation) {
        try {
            return objectMapper.writeValueAsString(evaluation);
        } catch (Exception e) {
            log.warn("Không serialize được ai_evaluation: {}", e.getMessage());
            return null;
        }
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

    private String resolveGapFocus(List<String> gapSkills) {
        if (gapSkills == null) {
            return null;
        }
        String joined = gapSkills.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .distinct()
                .limit(20)
                .collect(Collectors.joining(", "));
        return joined.isBlank() ? null : "Ưu tiên lỗ hổng kỹ năng/subtopic: " + joined;
    }

    /**
     * Chuẩn hóa danh sách skill user chọn (spec §7.10): bắt buộc, 1–5 skill sau khi gộp,
     * skill trùng sau normalize gộp lại và giữ độ khó cao hơn.
     */
    private List<SkillPlan> resolveSkillPlans(List<GenerateProgramRequest.SkillSelection> skills) {
        if (skills == null || skills.isEmpty()) {
            throw new BadRequestException("Vui lòng chọn một chủ đề trước khi tạo chương trình");
        }
        Map<String, SkillPlan> merged = new LinkedHashMap<>();
        for (GenerateProgramRequest.SkillSelection selection : skills) {
            if (selection == null || selection.getSkillName() == null || selection.getSkillName().isBlank()) {
                continue;
            }
            String skillName = selection.getSkillName().trim();
            // Phải trùng hàm với QuestionBankService.acquire, nếu lệch thì tra sai cell (§7.10).
            String skillKey = SkillKeys.normalize(skillName);
            if (skillKey.isEmpty()) {
                continue;
            }
            DifficultyLevel difficulty = selection.getDifficulty() == null
                    ? DifficultyLevel.INTERMEDIATE : selection.getDifficulty();
            merged.merge(skillKey, new SkillPlan(skillName, difficulty, selection.getSetId()),
                    (current, candidate) -> new SkillPlan(current.skillName(),
                            higherDifficulty(current.difficulty(), candidate.difficulty()),
                            current.setId() == null ? candidate.setId() : current.setId()));
        }
        if (merged.isEmpty()) {
            throw new BadRequestException("Tên kỹ năng không hợp lệ");
        }
        if (merged.size() > MAX_SKILLS_PER_PROGRAM) {
            throw new BadRequestException("Mỗi lần chỉ được tạo chương trình từ một chủ đề");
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

    // setId null = hệ thống tự chọn bộ; có giá trị = cấp đúng bộ user chọn ở màn danh sách.
    private record SkillPlan(String skillName, DifficultyLevel difficulty, Long setId) {
    }

    // Dữ liệu cần để chấm một câu, đọc trong TX ngắn rồi dùng ngoài TX.
    private record AnswerTarget(Long questionId, QuestionType questionType, String questionText,
                                String correctAnswer, String explanation) {
    }
}
