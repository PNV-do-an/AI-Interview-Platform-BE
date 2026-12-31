package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.common.exception.AiFeatureDisabledException;
import com.aiinterview.platform.common.exception.AIServiceException;
import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ForbiddenException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.model.dto.request.InterviewEvaluationRequest;
import com.aiinterview.platform.model.dto.request.PrepareInterviewRequest;
import com.aiinterview.platform.model.dto.request.StartInterviewRequest;
import com.aiinterview.platform.model.dto.request.SubmitAnswerRequest;
import com.aiinterview.platform.model.dto.response.InterviewAnswerResponse;
import com.aiinterview.platform.model.dto.response.InterviewCompetencyScoresResponse;
import com.aiinterview.platform.model.dto.response.InterviewReportResponse;
import com.aiinterview.platform.model.dto.response.InterviewResultResponse;
import com.aiinterview.platform.model.dto.response.InterviewRuntimeConfigResponse;
import com.aiinterview.platform.model.dto.response.InterviewSessionResponse;
import com.aiinterview.platform.model.dto.response.InterviewTranscriptEntry;
import com.aiinterview.platform.model.dto.response.LiveSessionTokenResponse;
import com.aiinterview.platform.model.entity.InterviewAnswer;
import com.aiinterview.platform.model.entity.InterviewReport;
import com.aiinterview.platform.model.entity.InterviewSession;
import com.aiinterview.platform.model.entity.QuizQuestion;
import com.aiinterview.platform.model.entity.JobDescription;
import com.aiinterview.platform.model.entity.ServicePackage;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.entity.UserCv;
import com.aiinterview.platform.model.enums.InterviewMode;
import com.aiinterview.platform.model.enums.InterviewPlan;
import com.aiinterview.platform.model.enums.InterviewSessionStatus;
import com.aiinterview.platform.model.repository.InterviewAnswerRepository;
import com.aiinterview.platform.model.repository.InterviewReportRepository;
import com.aiinterview.platform.model.repository.InterviewSessionRepository;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
import com.aiinterview.platform.model.repository.ServicePackageRepository;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.service.interview.AiLiveReportService;
import com.aiinterview.platform.service.interview.GeminiLiveTokenService;
import com.aiinterview.platform.service.interview.InterviewContext;
import com.aiinterview.platform.service.interview.InterviewContextService;
import com.aiinterview.platform.service.interview.InterviewSeedService;
import com.aiinterview.platform.service.interview.MockInterviewService;
import com.aiinterview.platform.service.admin.AiRuntimeSettings;
import com.aiinterview.platform.service.commerce.ServicePackageEntitlements;
import com.aiinterview.platform.service.ai.AvatarReportEvaluator;
import com.aiinterview.platform.service.ai.InterviewAiEngine;
import com.aiinterview.platform.service.ai.InterviewOffTopicFilter;
import com.aiinterview.platform.service.ai.credit.AiRateLimiter;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class MockInterviewServiceImpl implements MockInterviewService {

    /** Trần chống nhồi hội thoại: mỗi lượt ghi thêm một dòng interview_answers (spec 012). */
    static final int MAX_AVATAR_TURNS = 40;
    static final String OFF_TOPIC_ANSWER_FEEDBACK =
            "Câu trả lời hoặc câu hỏi lệch khỏi phạm vi phỏng vấn tuyển dụng.";

    /** Thang chấm decision-support do BE đề xuất và anh Huy duyệt 26/10; đổi thang phải tăng rubricVersion. */
    static final List<String> RUBRIC_DIMENSIONS = List.of("chuyenMon", "duAn", "tuDuy", "truyenDat", "mucKhop");

    private final InterviewSessionRepository sessionRepository;
    private final ServicePackageRepository servicePackageRepository;
    private final InterviewAnswerRepository answerRepository;
    private final InterviewReportRepository reportRepository;
    private final JobDescriptionRepository jobRepository;
    private final InterviewAiEngine aiEngine;
    private final AvatarReportEvaluator avatarReportEvaluator;
    private final InterviewSeedService interviewSeedService;
    private final PlatformTransactionManager transactionManager;
    private final AiRuntimeSettings aiRuntimeSettings;
    private final com.aiinterview.platform.service.ai.AvatarArchetypeEvaluationService avatarEvaluationService;
    private final UserCvRepository userCvRepository;
    private final InterviewContextService interviewContextService;
    private final GeminiLiveTokenService geminiLiveTokenService;
    private final AiLiveReportService aiLiveReportService;
    private final AiRateLimiter aiRateLimiter;
    private final ObjectMapper objectMapper;

    /**
     * Mở phiên phỏng vấn. Không bọc {@code @Transactional} ở đây: với phiên AVATAR có
     * {@code style}, bước lấy câu nền có thể gọi AI 3–10s — giữ connection suốt khoảng đó sẽ cạn pool.
     * Phần ghi DB chạy trong {@link TransactionTemplate}.
     */
    @Override
    public InterviewSessionResponse start(User candidate, StartInterviewRequest request) {
        // Admin tắt AI Interview ⇒ 503 trước khi chạm DB/AI, không tạo phiên treo.
        if (!aiRuntimeSettings.isInterviewEnabled()) {
            throw AiFeatureDisabledException.disabled("AI_INTERVIEW");
        }
        List<QuizQuestion> seeds = seedQuestions(candidate, request);
        return new TransactionTemplate(transactionManager)
                .execute(status -> toResponse(persistNewSession(candidate, request, seeds), 0));
    }

    @Override
    @Transactional(readOnly = true)
    public InterviewRuntimeConfigResponse getRuntimeConfig(User candidate) {
        // Kẹp theo trần gói để FE hiển thị/khởi tạo đúng; gửi lại giá trị này cũng không bị 400.
        ServicePackage pkg = effectivePackage(candidate);
        InterviewPlan plan = effectivePlan(candidate, pkg);
        Integer packageLiveMinutes = ServicePackageEntitlements.liveMaxMinutes(pkg);
        return InterviewRuntimeConfigResponse.builder()
                .interviewEnabled(aiRuntimeSettings.isInterviewEnabled())
                .defaultQuestionCount(Math.min(aiRuntimeSettings.defaultQuestionCount(),
                        plan.getMaxQuestionsPerSession()))
                .maxAnswerSeconds(aiRuntimeSettings.maxAnswerSeconds())
                .sttEnabled(aiRuntimeSettings.isSttEnabled())
                .liveMaxMinutes(packageLiveMinutes != null
                        ? packageLiveMinutes : interviewContextService.defaultMaxMinutes())
                .build();
    }

    /**
     * Phiên trả về kèm tham số runtime để FE áp giới hạn thời gian và bật/tắt STT ngay,
     * không phải gọi thêm config sau khi mở phiên.
     */
    private InterviewSessionResponse toResponse(InterviewSession session, int answeredCount) {
        InterviewSessionResponse response = InterviewSessionResponse.from(session, answeredCount);
        response.setMaxAnswerSeconds(aiRuntimeSettings.maxAnswerSeconds());
        response.setSttEnabled(aiRuntimeSettings.isSttEnabled());
        if (session.getMode() == InterviewMode.AI_LIVE) {
            response.setLiveMaxMinutes(readContext(session).maxMinutes());
        }
        return response;
    }

    private InterviewSession persistNewSession(User candidate, StartInterviewRequest request,
                                               List<QuizQuestion> seeds) {
        ServicePackage pkg = effectivePackage(candidate);
        InterviewPlan plan = effectivePlan(candidate, pkg);
        Integer aiInterviewLimit = ServicePackageEntitlements.aiInterviewLimit(pkg);

        if (aiInterviewLimit != null) {
            long used = sessionRepository.countByCandidateAndCreatedAtAfter(
                    candidate, packageQuotaStart(candidate, pkg));
            if (used >= aiInterviewLimit) {
                throw new BadRequestException("Bạn đã dùng hết " + aiInterviewLimit
                        + " lượt phỏng vấn AI của gói " + pkg.getName());
            }
        } else {
            LocalDateTime startOfDay = LocalDateTime.now().withHour(0).withMinute(0).withSecond(0).withNano(0);
            long todaySessions = sessionRepository.countByCandidateAndCreatedAtAfter(candidate, startOfDay);
            if (todaySessions >= plan.getSessionsPerDay()) {
                throw new BadRequestException("Bạn đã đạt giới hạn " + plan.getSessionsPerDay()
                        + " phiên phỏng vấn mỗi ngày của gói " + plan.name());
            }
        }

        int allowedCount;
        if (request.getMode() == InterviewMode.AI_LIVE) {
            // AI_LIVE is limited by minutes in the package, not by question count.
            allowedCount = 0;
        } else {
            boolean explicitCount = request.getQuestionCount() > 0;
            // Client bỏ trống số câu ⇒ lấy mặc định admin, nhưng không vượt trần của gói.
            int requestedCount = explicitCount
                    ? request.getQuestionCount()
                    : Math.min(aiRuntimeSettings.defaultQuestionCount(), plan.getMaxQuestionsPerSession());
            if (requestedCount > plan.getMaxQuestionsPerSession()) {
                throw new BadRequestException("Gói " + plan.name() + " cho phép tối đa "
                        + plan.getMaxQuestionsPerSession() + " câu mỗi phiên");
            }
            allowedCount = Math.min(requestedCount, plan.getMaxQuestionsPerSession());
        }

        InterviewSession session = new InterviewSession();
        session.setCandidate(candidate);
        session.setMode(request.getMode());
        session.setQuestionCount(allowedCount);

        if (request.getMode() == InterviewMode.AVATAR) {
            session.setJob(requireJob(request.getJobId(),
                    "Vui lòng chọn tin tuyển dụng cho phiên phỏng vấn avatar"));
            session.setTopic(session.getJob().getTitle());
            // Có style = user lấy bộ câu nền từ bank; bỏ trống thì avatar tự sinh câu như trước.
            session.setQuestions(new ArrayList<>(seeds));
        } else if (request.getMode() == InterviewMode.AI_LIVE) {
            // Quy trình AI call: CV đã phân tích + JD -> interview context -> Gemini Live.
            session.setJob(requireJob(request.getJobId(),
                    "Vui lòng chọn tin tuyển dụng cho phiên phỏng vấn AI Live"));
            session.setTopic(session.getJob().getTitle());
            UserCv cv = userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(candidate.getId())
                    .orElseThrow(() -> new BadRequestException(
                            "Vui lòng tải CV trước khi bắt đầu phỏng vấn AI Live"));
            session.setCvId(cv.getId());
            // Câu hỏi do Gemini Live sinh trong hội thoại, không lấy từ bank.
            session.setQuestions(new ArrayList<>());
            InterviewContext context = interviewContextService.build(
                    cv, session.getJob(), 0, ServicePackageEntitlements.liveMaxMinutes(pkg));
            try {
                session.setContextJson(objectMapper.writeValueAsString(context));
            } catch (Exception e) {
                throw new AIServiceException("Không lưu được interview context", e);
            }
        } else if (request.getMode() == InterviewMode.MOCK) {
            session.setJob(requireJob(request.getJobId(),
                    "Vui lòng chọn tin tuyển dụng để luyện phỏng vấn mô phỏng"));
            session.setTopic(session.getJob().getTitle());
            session.setQuestions(aiEngine.generateMockQuestions(session.getJob(), allowedCount));
        } else {
            if (request.getTopic() == null || request.getTopic().isBlank()) {
                throw new BadRequestException("Vui lòng nhập chủ đề luyện tập kiến thức");
            }
            session.setTopic(request.getTopic().trim());
            session.setQuestions(aiEngine.generateKnowledgeQuestions(session.getTopic(), allowedCount));
        }

        InterviewSession saved = sessionRepository.save(session);
        return saved;
    }

    /**
     * Câu nền của phiên avatar, chỉ sinh khi user chọn {@code style}. Bank/AI lỗi thì trả rỗng
     * (avatar tự sinh câu): phần phụ trợ không được chặn buổi phỏng vấn.
     */
    private List<QuizQuestion> seedQuestions(User candidate, StartInterviewRequest request) {
        if (request.getMode() != InterviewMode.AVATAR || request.getStyle() == null) {
            return List.of();
        }
        // Cùng phép kẹp với persistNewSession: số câu nền không vượt trần gói và số câu admin định.
        InterviewPlan plan = effectivePlan(candidate, effectivePackage(candidate));
        int requested = request.getQuestionCount() > 0
                ? request.getQuestionCount()
                : aiRuntimeSettings.defaultQuestionCount();
        int seedLimit = Math.min(requested, plan.getMaxQuestionsPerSession());
        PrepareInterviewRequest prepare = new PrepareInterviewRequest();
        prepare.setJobId(request.getJobId());
        prepare.setQuestionCount(seedLimit);
        prepare.setStyle(request.getStyle());
        try {
            List<QuizQuestion> seeds = interviewSeedService.prepare(candidate.getId(), prepare).getQuestions().stream()
                    .limit(seedLimit)
                    .map(seed -> {
                        QuizQuestion question = QuizQuestion.of(seed.getQuestionText(), List.of(), 0);
                        question.setArchetype(seed.getArchetype());
                        question.setSourceQuestionId(seed.getQuestionId());
                        return question;
                    })
                    .toList();
            log.info("Phiên avatar dùng {} câu nền từ bank (JD {}, style {})",
                    seeds.size(), request.getJobId(), request.getStyle());
            return seeds;
        } catch (RuntimeException e) {
            log.warn("Không lấy được câu nền cho JD {} ({}): {} — phiên dùng câu do AI tự sinh",
                    request.getJobId(), request.getStyle(), e.getMessage());
            return List.of();
        }
    }

    @Override
    @Transactional
    public InterviewAnswerResponse submitAnswer(User candidate, Long sessionId, SubmitAnswerRequest request) {
        sessionRepository.findByIdForUpdate(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Interview session not found"));
        InterviewSession session = ownSession(candidate, sessionId);
        if (session.getStatus() == InterviewSessionStatus.COMPLETED) {
            throw new BadRequestException("Phiên phỏng vấn đã kết thúc");
        }
        if (isConversational(session.getMode())) {
            if (!isPresent(request.getAnswerText())) {
                throw new BadRequestException("Câu trả lời không được để trống");
            }
            return submitAvatarTurn(session, request);
        }
        if (isPresent(request.getQuestionText())) {
            throw new BadRequestException("Chế độ này không nhận câu hỏi từ client");
        }

        int index = session.getCurrentQuestionIndex();
        if (index >= session.getQuestions().size()) {
            throw new BadRequestException("Tất cả câu hỏi đã được trả lời");
        }

        QuizQuestion quizQuestion = session.getQuestions().get(index);
        String question = quizQuestion.getQuestion();
        List<String> options = quizQuestion.getOptions();

        Integer selectedIndex = request.getSelectedOptionIndex();
        if (selectedIndex == null) {
            selectedIndex = mapAnswerToOptionIndex(request.getAnswerText(), options);
        }

        boolean hasValidIndex = selectedIndex != null && selectedIndex >= 0 && selectedIndex < options.size();
        boolean providedIndex = request.getSelectedOptionIndex() != null;
        if (providedIndex && !hasValidIndex) {
            throw new BadRequestException("Vui lòng chọn một đáp án");
        }
        if (!providedIndex && selectedIndex == null && !isPresent(request.getAnswerText())) {
            throw new BadRequestException("Vui lòng chọn một đáp án");
        }

        int score;
        String selectedText;
        String feedback;
        if (hasValidIndex) {
            boolean correct = selectedIndex == quizQuestion.getCorrectOptionIndex();
            score = correct ? 100 : 0;
            selectedText = options.get(selectedIndex);
            feedback = correct
                    ? "Chính xác."
                    : "Sai. Đáp án đúng là: " + options.get(quizQuestion.getCorrectOptionIndex()) + ".";
        } else {
            // Giữ tương thích với luồng tự luận cũ: không chọn đáp án thì chấm 0 điểm.
            score = 0;
            selectedText = isPresent(request.getAnswerText()) ? request.getAnswerText().trim() : "";
            feedback = "Sai. Đáp án đúng là: " + options.get(quizQuestion.getCorrectOptionIndex()) + ".";
        }

        InterviewAnswer answer = answerRepository
                .findBySessionAndQuestionIndex(session, index)
                .orElseGet(() -> InterviewAnswer.builder()
                        .session(session)
                        .questionIndex(index)
                        .question(question)
                        .build());
        answer.setAnswerText(selectedText);
        answer.setOptionsJson(quizQuestion.getOptionsJson());
        answer.setCorrectAnswer(options.get(quizQuestion.getCorrectOptionIndex()));
        answer.setSelectedOptionIndex(hasValidIndex ? selectedIndex : null);
        answer.setDurationSec(clampDuration(request.getDurationSec()));
        answer.setScore(score);
        answer.setFeedback(feedback);
        answerRepository.save(answer);

        session.setCurrentQuestionIndex(index + 1);
        sessionRepository.save(session);

        return InterviewAnswerResponse.from(answer);
    }

    /**
     * Một lượt hội thoại AVATAR: upsert theo (session, questionIndex) nên FE dán lại transcript
     * sau khi ứng viên sửa lời chỉ ghi đè đúng lượt đó, không tạo bản sao.
     * Không chấm điểm từng lượt — điểm của luồng này nằm ở {@code interview_report}.
     */
    private InterviewAnswerResponse submitAvatarTurn(InterviewSession session, SubmitAnswerRequest request) {
        int current = session.getCurrentQuestionIndex();
        int index = request.getQuestionIndex() == null ? current : request.getQuestionIndex();
        // Chặn trước khi ghi: retry của một request confirm bị timeout không được phép thành lượt mới.
        if (index > current) {
            throw new BadRequestException("Không ghi được vào lượt chưa tới, hãy trả lời lượt hiện tại");
        }
        if (index >= MAX_AVATAR_TURNS) {
            throw new BadRequestException("Phiên đã đạt số lượt tối đa, hãy kết thúc");
        }
        if (!isPresent(request.getQuestionText())) {
            throw new BadRequestException("Câu hỏi của lượt này không được để trống");
        }

        InterviewAnswer answer = answerRepository.findBySessionAndQuestionIndex(session, index).orElse(null);
        if (answer != null && answer.getConfirmedAt() != null) {
            throw new BadRequestException("Lượt này đã được chốt");
        }
        if (answer == null) {
            answer = InterviewAnswer.builder().session(session).questionIndex(index).build();
        }
        boolean confirm = request.getConfirm() == null || request.getConfirm();

        answer.setQuestion(request.getQuestionText().trim());
        answer.setAnswerText(request.getAnswerText());
        answer.setDurationSec(clampDuration(request.getDurationSec()));
        if (confirm) {
            answer.setConfirmedAt(LocalDateTime.now());
        }
        answerRepository.save(answer);

        if (confirm) {
            session.setCurrentQuestionIndex(index + 1);
            sessionRepository.save(session);
        }
        return InterviewAnswerResponse.from(answer);
    }

    /**
     * Cấp ephemeral token Gemini Live cho phiên AI_LIVE đang mở của chính ứng viên.
     * Không cần transaction: chỉ đọc session + context đã lưu và gọi HTTP tới Google.
     */
    @Override
    public LiveSessionTokenResponse mintLiveToken(User candidate, Long sessionId) {
        InterviewSession session = ownSession(candidate, sessionId);
        if (session.getMode() != InterviewMode.AI_LIVE) {
            throw new BadRequestException("Chỉ phiên phỏng vấn AI Live mới cần token thoại");
        }
        if (session.getStatus() != InterviewSessionStatus.IN_PROGRESS) {
            throw new BadRequestException("Phiên phỏng vấn đã kết thúc");
        }
        // Cùng bộ đếm sliding-window với các feature AI khác để chặn spam mint token.
        aiRateLimiter.acquire(String.valueOf(candidate.getId()), "AI_INTERVIEW_LIVE_TOKEN");
        InterviewContext context = readContext(session);
        Integer packageMinutes = ServicePackageEntitlements.liveMaxMinutes(effectivePackage(candidate));
        if (packageMinutes != null && packageMinutes != context.maxMinutes()) {
            context = new InterviewContext(context.language(), packageMinutes, context.targetQuestions(),
                    context.candidateSummary(), context.skills(), context.experienceHighlights(),
                    context.educationHighlights(), context.jobRequirements(), context.focusTopics());
        }
        String instruction = interviewContextService.systemInstruction(
                context, session.getTopic(), null);
        return geminiLiveTokenService.mint(instruction, context.maxMinutes());
    }

    @Override
    public InterviewResultResponse finish(User candidate, Long sessionId) {
        InterviewSession session = ownSession(candidate, sessionId);
        if (session.getMode() == InterviewMode.AVATAR) {
            avatarEvaluationService.finish(candidate, sessionId);
            // finish() is intentionally non-transactional while AI runs. This self-call would
            // bypass getResult()'s @Transactional proxy and access lazy JobDescription detached.
            return new TransactionTemplate(transactionManager)
                    .execute(tx -> getResult(candidate, sessionId));
        }
        if (session.getMode() == InterviewMode.AI_LIVE) {
            // Keep the Gemini evaluation outside a long-running DB transaction.
            return finishQuiz(candidate, sessionId);
        }
        return new TransactionTemplate(transactionManager).execute(tx -> finishQuiz(candidate, sessionId));
    }

    private InterviewResultResponse finishQuiz(User candidate, Long sessionId) {
        InterviewSession session = ownSession(candidate, sessionId);
        List<InterviewAnswer> answers = answerRepository.findBySessionOrderByQuestionIndexAsc(session);
        boolean needsClose = session.getStatus() != InterviewSessionStatus.COMPLETED;

        if (session.getMode() == InterviewMode.AI_LIVE) {
            // Transaction ngắn chỉ cho phần ghi DB; báo cáo AI chạy sau đó, không giữ connection.
            if (needsClose) {
                new TransactionTemplate(transactionManager)
                        .executeWithoutResult(status -> closeSession(session, answers));
            }
            ensureAiLiveReport(sessionId);
        } else if (needsClose) {
            new TransactionTemplate(transactionManager)
                    .executeWithoutResult(status -> closeSession(session, answers));
        }
        // Gọi getResult qua self-invocation sẽ bỏ qua @Transactional của nó;
        // mở transaction tường minh để lazy JobDescription trong response đọc được.
        return new TransactionTemplate(transactionManager).execute(status -> getResult(candidate, sessionId));
    }

    private void closeSession(InterviewSession session, List<InterviewAnswer> answers) {
        if (!isConversational(session.getMode())) {
            double avg = answers.stream()
                    .filter(a -> a.getScore() != null)
                    .mapToInt(InterviewAnswer::getScore)
                    .average()
                    .orElse(0);
            session.setOverallScore(answers.isEmpty() ? 0 : (int) Math.round(avg));
        }
        // Phiên hội thoại để overallScore null: điểm thật nằm ở interview_report.
        session.setStatus(InterviewSessionStatus.COMPLETED);
        session.setCompletedAt(LocalDateTime.now());
        sessionRepository.save(session);
    }

    /**
     * Báo cáo AI cho phiên AI_LIVE: gọi Gemini chấm từ transcript + context; lỗi AI
     * (thiếu key, hết credit, output sai) thì rơi về rubric tất định để buổi phỏng vấn
     * luôn có báo cáo.
     */
    private void ensureAiLiveReport(Long sessionId) {
        InterviewSession session = sessionRepository.findById(sessionId).orElse(null);
        if (session == null) {
            return;
        }
        InterviewReport existing = reportRepository.findBySession(session).orElse(null);
        if (existing != null
                && !AvatarReportEvaluator.AUTO_RUBRIC_VERSION.equals(existing.getRubricVersion())) {
            return;
        }
        List<InterviewAnswer> answers = answerRepository.findBySessionOrderByQuestionIndexAsc(session);
        if (answers.isEmpty()) {
            ensureAvatarReport(session, answers);
            return;
        }
        List<InterviewAnswer> validAnswers = new ArrayList<>();
        List<InterviewAnswer> offTopicAnswers = new ArrayList<>();
        for (InterviewAnswer answer : answers) {
            if (answer.getAnswerText() == null || answer.getAnswerText().isBlank()) {
                continue;
            }
            if (InterviewOffTopicFilter.check(answer.getAnswerText()).offTopic()) {
                answer.setScore(0);
                answer.setFeedback(OFF_TOPIC_ANSWER_FEEDBACK);
                offTopicAnswers.add(answer);
            } else {
                validAnswers.add(answer);
            }
        }
        if (!offTopicAnswers.isEmpty()) {
            answerRepository.saveAll(offTopicAnswers);
        }
        if (validAnswers.isEmpty()) {
            saveOffTopicZeroReport(session, existing, offTopicAnswers.size());
            return;
        }
        try {
            AiLiveReportService.Evaluation evaluation = aiLiveReportService.evaluate(
                    readContext(session), session.getTopic(), validAnswers, offTopicAnswers.size());
            applyAiLiveAnswerFeedback(validAnswers, evaluation.answers());
            InterviewReport report = existing != null
                    ? existing
                    : InterviewReport.builder().session(session).build();
            report.setChuyenMon(evaluation.chuyenMon());
            report.setDuAn(evaluation.duAn());
            report.setTuDuy(evaluation.tuDuy());
            report.setTruyenDat(evaluation.truyenDat());
            report.setMucKhop(evaluation.mucKhop());
            report.setOverallScore(evaluation.overallScore());
            report.setStrengths(evaluation.strengths());
            report.setImprovements(evaluation.improvements());
            report.setRubricVersion(AiLiveReportService.RUBRIC_VERSION);
            InterviewReport saved = reportRepository.save(report);
            log.info("AI Live evaluation stored: reportId={}, sessionId={}, overallScore={}, offTopicCount={}",
                    saved.getId(), sessionId, saved.getOverallScore(), offTopicAnswers.size());
        } catch (RuntimeException e) {
            log.warn("Không sinh được báo cáo AI cho phiên {} ({}): dùng rubric tất định",
                    sessionId, e.getMessage());
            ensureAvatarReport(session, validAnswers);
        }
    }

    /**
     * Khi toàn bộ lượt trả lời đều lệch chủ đề hoặc rỗng: bỏ qua gọi LLM (0 token)
     * và lưu báo cáo 0 điểm kèm ghi chú rõ ràng.
     */
    private void saveOffTopicZeroReport(InterviewSession session, InterviewReport existing, int offTopicCount) {
        InterviewReport report = existing != null
                ? existing
                : InterviewReport.builder().session(session).build();
        report.setChuyenMon(0);
        report.setDuAn(0);
        report.setTuDuy(0);
        report.setTruyenDat(0);
        report.setMucKhop(0);
        report.setOverallScore(0);
        report.setStrengths("");
        String improvements = offTopicCount > 0
                ? "Buổi phỏng vấn chưa có câu trả lời hợp lệ đúng trọng tâm tuyển dụng (phát hiện "
                  + offTopicCount
                  + " lượt lệch chủ đề). Vui lòng tập trung trả lời trực tiếp câu hỏi chuyên môn và kinh nghiệm thực tế ở các phiên sau."
                : "Buổi phỏng vấn chưa có câu trả lời hợp lệ để đánh giá chuyên môn.";
        report.setImprovements(improvements);
        report.setRubricVersion(AiLiveReportService.OFF_TOPIC_RUBRIC_VERSION);
        InterviewReport saved = reportRepository.save(report);
        log.info("AI Live off-topic zero report stored without LLM call: reportId={}, sessionId={}, offTopicCount={}",
                saved.getId(), session.getId(), offTopicCount);
    }

    /** Ghi nhận xét từng lượt do AI chấm; index lạ bị bỏ qua, không tạo dòng mới. */
    private void applyAiLiveAnswerFeedback(List<InterviewAnswer> answers,
                                           Map<Integer, AiLiveReportService.AnswerFeedback> byIndex) {
        if (byIndex == null || byIndex.isEmpty()) {
            return;
        }
        List<InterviewAnswer> changed = new ArrayList<>();
        for (InterviewAnswer answer : answers) {
            AiLiveReportService.AnswerFeedback feedback = byIndex.get(answer.getQuestionIndex());
            if (feedback == null) {
                continue;
            }
            answer.setScore(feedback.score());
            answer.setFeedback(feedback.feedback());
            changed.add(answer);
        }
        if (!changed.isEmpty()) {
            answerRepository.saveAll(changed);
        }
    }

    /** Đọc context đã lưu khi mở phiên; hỏng/thiếu thì dùng context tối thiểu, không chặn báo cáo. */
    private InterviewContext readContext(InterviewSession session) {
        if (isPresent(session.getContextJson())) {
            try {
                return objectMapper.readValue(session.getContextJson(), InterviewContext.class);
            } catch (Exception e) {
                log.warn("Không đọc được context của phiên {}: {}", session.getId(), e.getMessage());
            }
        }
        return interviewContextService.fallback(session.getQuestionCount());
    }

    private static boolean isConversational(InterviewMode mode) {
        return mode == InterviewMode.AVATAR || mode == InterviewMode.AI_LIVE;
    }

    /**
     * Tạo báo cáo tự động từ transcript đã chốt nếu phiên AVATAR chưa có báo cáo.
     * Báo cáo do AI service gửi lên sau đó có thể thay thế bản tự động này một lần.
     */
    private void ensureAvatarReport(InterviewSession session, List<InterviewAnswer> answers) {
        InterviewReport existing = reportRepository.findBySession(session).orElse(null);
        if (existing != null) {
            // Bản tự động cũ có thể thiếu nhận xét từng câu: bù lại, không đụng báo cáo AI đã nộp.
            if (AvatarReportEvaluator.AUTO_RUBRIC_VERSION.equals(existing.getRubricVersion())) {
                applyAnswerFeedback(answers, avatarReportEvaluator.evaluateAnswers(answers));
            }
            return;
        }
        AvatarReportEvaluator.Evaluation evaluation = avatarReportEvaluator.evaluate(answers);
        applyAnswerFeedback(answers, avatarReportEvaluator.evaluateAnswers(answers));
        InterviewReport report = InterviewReport.builder()
                .session(session)
                .chuyenMon(evaluation.chuyenMon())
                .duAn(evaluation.duAn())
                .tuDuy(evaluation.tuDuy())
                .truyenDat(evaluation.truyenDat())
                .mucKhop(evaluation.mucKhop())
                .overallScore(evaluation.overallScore())
                .strengths(evaluation.strengths())
                .improvements(evaluation.improvements())
                .rubricVersion(evaluation.rubricVersion())
                .build();
        InterviewReport saved = reportRepository.save(report);
        log.info("Avatar auto evaluation stored: reportId={}, sessionId={}, overallScore={}",
                saved.getId(), session.getId(), saved.getOverallScore());
    }

    /** Ghi nhận xét tất định vào từng dòng interview_answers của phiên AVATAR. */
    private void applyAnswerFeedback(List<InterviewAnswer> answers,
                                     Map<Integer, AvatarReportEvaluator.AnswerFeedback> byIndex) {
        if (byIndex.isEmpty()) {
            return;
        }
        List<InterviewAnswer> changed = new ArrayList<>();
        for (InterviewAnswer answer : answers) {
            AvatarReportEvaluator.AnswerFeedback feedback = byIndex.get(answer.getQuestionIndex());
            if (feedback == null) {
                continue;
            }
            answer.setScore(feedback.score());
            answer.setFeedback(feedback.feedback());
            changed.add(answer);
        }
        if (!changed.isEmpty()) {
            answerRepository.saveAll(changed);
        }
    }

    /** Áp nhận xét từng câu do AI service gửi lên; index lạ bị bỏ qua, không tạo dòng mới. */
    private void applyRequestedAnswerFeedback(InterviewSession session,
                                              List<InterviewEvaluationRequest.AnswerEvaluation> evaluations) {
        if (evaluations == null || evaluations.isEmpty()) {
            return;
        }
        List<InterviewAnswer> answers = answerRepository.findBySessionOrderByQuestionIndexAsc(session);
        List<InterviewAnswer> changed = new ArrayList<>();
        for (InterviewEvaluationRequest.AnswerEvaluation evaluation : evaluations) {
            if (evaluation.getIndex() == null) {
                continue;
            }
            InterviewAnswer answer = answers.stream()
                    .filter(a -> a.getQuestionIndex() == evaluation.getIndex())
                    .findFirst()
                    .orElse(null);
            if (answer == null) {
                continue;
            }
            boolean dirty = false;
            if (evaluation.getScore() != null) {
                answer.setScore(evaluation.getScore());
                dirty = true;
            }
            if (evaluation.getFeedback() != null && !evaluation.getFeedback().isBlank()) {
                String feedback = evaluation.getFeedback().trim();
                answer.setFeedback(feedback.length() > 2000 ? feedback.substring(0, 2000) : feedback);
                dirty = true;
            }
            if (dirty) {
                changed.add(answer);
            }
        }
        if (!changed.isEmpty()) {
            answerRepository.saveAll(changed);
        }
    }

    @Override
    @Transactional
    public InterviewReportResponse submitEvaluation(User candidate, Long sessionId,
                                                    InterviewEvaluationRequest request) {
        InterviewSession session = ownSession(candidate, sessionId);
        if (session.getStatus() != InterviewSessionStatus.COMPLETED) {
            throw new BadRequestException("Phiên chưa kết thúc");
        }
        if (!isConversational(session.getMode())) {
            throw new BadRequestException("Rubric chỉ dùng cho phiên phỏng vấn hội thoại");
        }
        InterviewReport existing = reportRepository.findBySession(session).orElse(null);
        if (existing != null && !AvatarReportEvaluator.AUTO_RUBRIC_VERSION.equals(existing.getRubricVersion())) {
            throw new BadRequestException("Báo cáo đã được nộp cho phiên này");
        }

        // Version tự động là cờ nội bộ, không phải giá trị client được phép nộp; nếu không chặn,
        // client có thể gửi lại đúng version này để thay báo cáo nhiều lần.
        String rubricVersion = request.getRubricVersion().trim();
        if (AvatarReportEvaluator.AUTO_RUBRIC_VERSION.equals(rubricVersion)) {
            throw new BadRequestException("rubricVersion không được dùng version của báo cáo tự động");
        }

        // Validate trước khi sửa báo cáo tự động: rubric sai không được làm mất báo cáo đang có.
        int[] dims = validateRubric(request.getRubric());
        int total = (int) Math.round((dims[0] + dims[1] + dims[2] + dims[3] + dims[4]) / (double) dims.length);
        applyRequestedAnswerFeedback(session, request.getAnswers());

        InterviewReport report = existing != null
                ? existing
                : InterviewReport.builder().session(session).build();
        report.setChuyenMon(dims[0]);
        report.setDuAn(dims[1]);
        report.setTuDuy(dims[2]);
        report.setTruyenDat(dims[3]);
        report.setMucKhop(dims[4]);
        report.setOverallScore(total);
        report.setStrengths(request.getStrengths());
        report.setImprovements(request.getImprovements());
        report.setRubricVersion(rubricVersion);
        InterviewReport saved = reportRepository.save(report);
        log.info("Avatar evaluation stored: reportId={}, sessionId={}, overallScore={}, replacesAuto={}",
                saved.getId(), sessionId, total, existing != null);
        return InterviewReportResponse.from(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public InterviewReportResponse getReport(User candidate, Long sessionId) {
        InterviewSession session = ownSession(candidate, sessionId);
        return reportRepository.findBySession(session)
                .map(InterviewReportResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Chưa có báo cáo cho phiên phỏng vấn này"));
    }

    /** Đúng 5 chiều, mỗi chiều integer 0..100; sai thì 400 kèm danh sách chiều, không lưu nửa rubric. */
    private int[] validateRubric(Map<String, Object> rubric) {
        if (rubric == null || rubric.isEmpty()) {
            throw new BadRequestException("Rubric phải có đủ " + RUBRIC_DIMENSIONS);
        }
        int[] values = new int[RUBRIC_DIMENSIONS.size()];
        List<String> missing = new ArrayList<>();
        List<String> invalid = new ArrayList<>();
        for (int i = 0; i < RUBRIC_DIMENSIONS.size(); i++) {
            String dim = RUBRIC_DIMENSIONS.get(i);
            if (!rubric.containsKey(dim)) {
                missing.add(dim);
                continue;
            }
            Integer score = toScore(rubric.get(dim));
            if (score == null) {
                invalid.add(dim);
            } else {
                values[i] = score;
            }
        }
        List<String> extra = rubric.keySet().stream().filter(k -> !RUBRIC_DIMENSIONS.contains(k)).toList();

        List<String> problems = new ArrayList<>();
        if (!missing.isEmpty()) {
            problems.add("thiếu chiều " + missing);
        }
        if (!extra.isEmpty()) {
            problems.add("chiều không có trong thang chấm " + extra);
        }
        if (!invalid.isEmpty()) {
            problems.add("không phải số nguyên 0..100 " + invalid);
        }
        if (!problems.isEmpty()) {
            throw new BadRequestException("Rubric không hợp lệ: " + String.join("; ", problems));
        }
        return values;
    }

    private static Integer toScore(Object value) {
        if (!(value instanceof Number number)) {
            return null;
        }
        double d = number.doubleValue();
        if (d != Math.floor(d) || d < 0 || d > 100) {
            return null;
        }
        return (int) d;
    }

    @Override
    @Transactional(readOnly = true)
    public InterviewResultResponse getResult(User candidate, Long sessionId) {
        InterviewSession session = ownSession(candidate, sessionId);
        List<InterviewAnswer> answers = answerRepository.findBySessionOrderByQuestionIndexAsc(session);
        int correctCount = (int) answers.stream().filter(a -> a.getScore() != null && a.getScore() >= 100).count();
        return InterviewResultResponse.builder()
                .session(toResponse(session, answers.size()))
                .answers(answers.stream().map(InterviewAnswerResponse::from).toList())
                .transcript(answers.stream().map(InterviewTranscriptEntry::from).toList())
                .totalQuestions(session.getQuestions().size())
                .correctCount(correctCount)
                .score(session.getOverallScore())
                .report(reportRepository.findBySession(session)
                        .map(InterviewReportResponse::from)
                        .orElse(null))
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<InterviewSessionResponse> getMySessions(User candidate, int page, int size) {
        Page<InterviewSession> sessions = sessionRepository.findByCandidateOrderByCreatedAtDesc(
                candidate, PageRequest.of(page, size));
        if (sessions.isEmpty()) return sessions.map(s -> toResponse(s, 0));
        var counts = answerRepository.countBySessionIds(
                        sessions.getContent().stream().map(InterviewSession::getId).toList())
                .stream().collect(java.util.stream.Collectors.toMap(
                        InterviewAnswerRepository.SessionAnswerCount::getSessionId,
                        InterviewAnswerRepository.SessionAnswerCount::getAnswerCount));
        return sessions.map(s -> toResponse(s, counts.getOrDefault(s.getId(), 0L).intValue()));
    }

    @Override
    @Transactional(readOnly = true)
    public InterviewCompetencyScoresResponse getMyCompetencyScores(User candidate) {
        return reportRepository.averageCompetenciesForCandidate(candidate.getId());
    }

    @Override
    @Transactional
    public void deleteSession(User candidate, Long sessionId) {
        InterviewSession session = ownSession(candidate, sessionId);
        // interview_answers và interview_report giữ FK session_id nên phải xóa trước, nếu không DB chặn.
        reportRepository.deleteBySession(session);
        answerRepository.deleteAll(answerRepository.findBySessionOrderByQuestionIndexAsc(session));
        sessionRepository.delete(session);
    }

    /** Current paid package while it is valid; otherwise the cheapest active package edited by admin. */
    private ServicePackage effectivePackage(User candidate) {
        ServicePackage owned = candidate.getServicePackage();
        LocalDateTime expiresAt = candidate.getServicePackageExpiresAt();
        if (owned != null && (expiresAt == null || expiresAt.isAfter(LocalDateTime.now()))) {
            return owned;
        }
        return servicePackageRepository.findByActiveTrueOrderByPriceAsc().stream()
                .findFirst()
                .orElse(null);
    }

    private InterviewPlan effectivePlan(User candidate, ServicePackage pkg) {
        if (pkg != null) {
            return ServicePackageEntitlements.planFor(pkg);
        }
        return candidate.getInterviewPlan() == null ? InterviewPlan.FREE : candidate.getInterviewPlan();
    }

    private LocalDateTime packageQuotaStart(User candidate, ServicePackage pkg) {
        if (pkg != null && pkg == candidate.getServicePackage() && candidate.getServicePackageStartedAt() != null) {
            return candidate.getServicePackageStartedAt();
        }
        // Default free package: quota resets each day.
        return LocalDateTime.now().withHour(0).withMinute(0).withSecond(0).withNano(0);
    }

    private JobDescription requireJob(Long jobId, String missingMessage) {
        if (jobId == null) {
            throw new BadRequestException(missingMessage);
        }
        return jobRepository.findByIdAndDeletedAtIsNull(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tin tuyển dụng"));
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    /** Không cho client ghi thời gian vượt trần admin cấu hình (và không nhận số âm). */
    private Integer clampDuration(Integer durationSec) {
        if (durationSec == null) {
            return null;
        }
        return Math.min(Math.max(durationSec, 0), aiRuntimeSettings.maxAnswerSeconds());
    }

    private Integer mapAnswerToOptionIndex(String answerText, List<String> options) {
        if (!isPresent(answerText) || options == null || options.isEmpty()) {
            return null;
        }
        String a = answerText.trim();
        // Ký tự A/B/C/D
        if (a.length() == 1) {
            char c = Character.toUpperCase(a.charAt(0));
            if (c >= 'A' && c < 'A' + options.size()) {
                return c - 'A';
            }
            if (Character.isDigit(c)) {
                int n = c - '1';
                if (n >= 0 && n < options.size()) {
                    return n;
                }
            }
        }
        // "A." hoặc "A)" ...
        if (a.length() >= 2 && (a.charAt(1) == '.' || a.charAt(1) == ')' || a.charAt(1) == ':')) {
            char c = Character.toUpperCase(a.charAt(0));
            if (c >= 'A' && c < 'A' + options.size()) {
                return c - 'A';
            }
        }
        // Khớp nội dung đáp án
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).equalsIgnoreCase(a)) {
                return i;
            }
        }
        return null;
    }

    private InterviewSession ownSession(User candidate, Long sessionId) {
        InterviewSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy phiên phỏng vấn"));
        if (!session.getCandidate().getId().equals(candidate.getId())) {
            // 403 chứ không 404: id người khác tồn tại hay không là thông tin không lộ ra.
            throw new ForbiddenException("Bạn không có quyền truy cập phiên phỏng vấn này");
        }
        return session;
    }
}
