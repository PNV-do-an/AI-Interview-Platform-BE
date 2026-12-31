package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.common.exception.AiFeatureDisabledException;
import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.model.dto.request.PrepareInterviewRequest;
import com.aiinterview.platform.model.dto.request.StartInterviewRequest;
import com.aiinterview.platform.model.dto.response.InterviewRuntimeConfigResponse;
import com.aiinterview.platform.model.dto.response.InterviewSeedPlanResponse;
import com.aiinterview.platform.model.dto.response.InterviewSessionResponse;
import com.aiinterview.platform.model.dto.response.LiveSessionTokenResponse;
import com.aiinterview.platform.model.dto.response.QuizQuestionResponse;
import com.aiinterview.platform.model.entity.InterviewAnswer;
import com.aiinterview.platform.model.entity.InterviewReport;
import com.aiinterview.platform.model.entity.InterviewSession;
import com.aiinterview.platform.model.entity.JobDescription;
import com.aiinterview.platform.model.entity.ServicePackage;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.entity.UserCv;
import com.aiinterview.platform.model.enums.InterviewMode;
import com.aiinterview.platform.model.enums.InterviewSessionStatus;
import com.aiinterview.platform.model.enums.InterviewStyle;
import com.aiinterview.platform.model.repository.InterviewAnswerRepository;
import com.aiinterview.platform.model.repository.InterviewReportRepository;
import com.aiinterview.platform.model.repository.InterviewSessionRepository;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.service.admin.AiRuntimeSettings;
import com.aiinterview.platform.service.ai.AvatarReportEvaluator;
import com.aiinterview.platform.service.ai.InterviewAiEngine;
import com.aiinterview.platform.service.ai.credit.AiRateLimiter;
import com.aiinterview.platform.service.interview.AiLiveReportService;
import com.aiinterview.platform.service.interview.GeminiLiveTokenService;
import com.aiinterview.platform.service.interview.InterviewContext;
import com.aiinterview.platform.service.interview.InterviewContextService;
import com.aiinterview.platform.service.interview.InterviewSeedService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Mở phiên phỏng vấn: nhánh phiên avatar lấy bộ câu nền từ bank (JD + style). */
class MockInterviewServiceImplTest {

    private static final Long JOB_ID = 7L;
    private static final Long USER_ID = 9L;

    private final InterviewSessionRepository sessionRepository = mock(InterviewSessionRepository.class);
    private final com.aiinterview.platform.model.repository.ServicePackageRepository servicePackageRepository =
            mock(com.aiinterview.platform.model.repository.ServicePackageRepository.class);
    private final InterviewAnswerRepository answerRepository = mock(InterviewAnswerRepository.class);
    private final InterviewReportRepository reportRepository = mock(InterviewReportRepository.class);
    private final JobDescriptionRepository jobRepository = mock(JobDescriptionRepository.class);
    private final InterviewAiEngine aiEngine = mock(InterviewAiEngine.class);
    private final AvatarReportEvaluator avatarReportEvaluator = mock(AvatarReportEvaluator.class);
    private final InterviewSeedService seedService = mock(InterviewSeedService.class);
    private final AiRuntimeSettings aiRuntimeSettings = mock(AiRuntimeSettings.class);
    private final UserCvRepository userCvRepository = mock(UserCvRepository.class);
    private final InterviewContextService interviewContextService = mock(InterviewContextService.class);
    private final GeminiLiveTokenService geminiLiveTokenService = mock(GeminiLiveTokenService.class);
    private final AiLiveReportService aiLiveReportService = mock(AiLiveReportService.class);
    private final AiRateLimiter aiRateLimiter = mock(AiRateLimiter.class);

    private final MockInterviewServiceImpl service = new MockInterviewServiceImpl(
            sessionRepository, servicePackageRepository, answerRepository, reportRepository, jobRepository, aiEngine,
            avatarReportEvaluator, seedService,
            mock(PlatformTransactionManager.class), aiRuntimeSettings,
            mock(com.aiinterview.platform.service.ai.AvatarArchetypeEvaluationService.class),
            userCvRepository, interviewContextService, geminiLiveTokenService,
            aiLiveReportService, aiRateLimiter, new ObjectMapper());

    @BeforeEach
    void setUpRuntimeSettings() {
        when(aiRuntimeSettings.isInterviewEnabled()).thenReturn(true);
        when(aiRuntimeSettings.defaultQuestionCount()).thenReturn(5);
        when(aiRuntimeSettings.maxAnswerSeconds()).thenReturn(180);
        when(aiRuntimeSettings.isSttEnabled()).thenReturn(true);
    }

    @Test
    void listsSessionsWithOneGroupedCountAndZeroForUnansweredSessions() {
        User candidate = User.builder().id(USER_ID).build();
        InterviewSession first = InterviewSession.builder().id(11L).candidate(candidate).build();
        InterviewSession second = InterviewSession.builder().id(12L).candidate(candidate).build();
        when(sessionRepository.findByCandidateOrderByCreatedAtDesc(eq(candidate), any()))
                .thenReturn(new PageImpl<>(List.of(first, second), PageRequest.of(0, 10), 2));
        InterviewAnswerRepository.SessionAnswerCount count =
                mock(InterviewAnswerRepository.SessionAnswerCount.class);
        when(count.getSessionId()).thenReturn(11L);
        when(count.getAnswerCount()).thenReturn(3L);
        when(answerRepository.countBySessionIds(List.of(11L, 12L))).thenReturn(List.of(count));

        var result = service.getMySessions(candidate, 0, 10);

        assertThat(result.getContent()).extracting(InterviewSessionResponse::getAnsweredCount)
                .containsExactly(3, 0);
        assertThat(result.getTotalElements()).isEqualTo(2);
        verify(answerRepository).countBySessionIds(List.of(11L, 12L));
        verify(answerRepository, never()).findBySessionOrderByQuestionIndexAsc(any());
    }

    @Test
    void refusesToOpenASessionWhenAdminDisablesAiInterview() {
        when(aiRuntimeSettings.isInterviewEnabled()).thenReturn(false);

        assertThatThrownBy(() -> service.start(candidate(), avatarRequest(InterviewStyle.TECHNICAL)))
                .isInstanceOf(AiFeatureDisabledException.class);

        verifyNoInteractions(sessionRepository);
        verifyNoInteractions(seedService);
    }

    @Test
    void usesAdminDefaultQuestionCountWhenClientLeavesItBlank() {
        givenJob();
        when(aiRuntimeSettings.defaultQuestionCount()).thenReturn(4);
        when(aiEngine.generateMockQuestions(any(), any(Integer.class))).thenReturn(List.of());
        when(sessionRepository.save(any(InterviewSession.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        StartInterviewRequest request = new StartInterviewRequest();
        request.setMode(InterviewMode.MOCK);
        request.setJobId(JOB_ID);
        request.setQuestionCount(0);

        service.start(candidate(), request);

        verify(aiEngine).generateMockQuestions(any(JobDescription.class), eq(4));
        ArgumentCaptor<InterviewSession> saved = ArgumentCaptor.forClass(InterviewSession.class);
        verify(sessionRepository).save(saved.capture());
        assertThat(saved.getValue().getQuestionCount()).isEqualTo(4);
    }

    @Test
    void clampsAdminDefaultQuestionCountToTheCandidatesPlan() {
        when(aiRuntimeSettings.defaultQuestionCount()).thenReturn(10);
        when(aiRuntimeSettings.maxAnswerSeconds()).thenReturn(300);
        when(aiRuntimeSettings.isSttEnabled()).thenReturn(false);

        // candidate() chưa có gói => FREE, trần 5 câu mỗi phiên.
        InterviewRuntimeConfigResponse config = service.getRuntimeConfig(candidate());

        assertThat(config.getDefaultQuestionCount()).isEqualTo(5);
        assertThat(config.getMaxAnswerSeconds()).isEqualTo(300);
        assertThat(config.isSttEnabled()).isFalse();
    }

    @Test
    void capsAvatarSeedsAndSessionCountToThePlanWhenClientLeavesCountBlank() {
        givenJob();
        when(aiRuntimeSettings.defaultQuestionCount()).thenReturn(10);
        InterviewSeedPlanResponse.Seed[] seeds = new InterviewSeedPlanResponse.Seed[10];
        for (int i = 0; i < seeds.length; i++) {
            seeds[i] = seed("Câu nền " + (i + 1));
        }
        when(seedService.prepare(anyLong(), any())).thenReturn(plan(seeds));
        when(sessionRepository.save(any(InterviewSession.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        StartInterviewRequest request = avatarRequest(InterviewStyle.BALANCED);
        request.setQuestionCount(0);

        InterviewSessionResponse response = service.start(candidate(), request);

        // FREE có trần 5 câu: cả session, câu nền và yêu cầu prepare đều phải bị kẹp còn 5.
        assertThat(response.getQuestionCount()).isEqualTo(5);
        assertThat(response.getQuestions()).hasSize(5);
        ArgumentCaptor<PrepareInterviewRequest> asked = ArgumentCaptor.forClass(PrepareInterviewRequest.class);
        verify(seedService).prepare(any(), asked.capture());
        assertThat(asked.getValue().getQuestionCount()).isEqualTo(5);
    }

    @Test
    void fillsAvatarQuestionsWithTheBankSeedsWhenStyleIsChosen() {
        // Arrange: JD có, bank trả 2 câu nền
        givenJob();
        when(seedService.prepare(anyLong(), any())).thenReturn(plan(
                seed("So sánh volume và bind mount trong Docker"),
                seed("Bạn debug một container không lên như thế nào?")));
        when(sessionRepository.save(any(InterviewSession.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        InterviewSessionResponse response = service.start(candidate(), avatarRequest(InterviewStyle.TECHNICAL));

        // Assert: câu nền được ghi vào phiên và trả về nguyên văn cho FE
        assertThat(response.getQuestions()).extracting(QuizQuestionResponse::getQuestion)
                .containsExactly("So sánh volume và bind mount trong Docker",
                        "Bạn debug một container không lên như thế nào?");
        assertThat(response.getQuestionCount()).isEqualTo(2);
        assertThat(response.getMode()).isEqualTo(InterviewMode.AVATAR);
        assertThat(response.getJobTitle()).isEqualTo("Backend Developer");

        ArgumentCaptor<InterviewSession> saved = ArgumentCaptor.forClass(InterviewSession.class);
        verify(sessionRepository).save(saved.capture());
        assertThat(saved.getValue().getQuestions()).hasSize(2);
        assertThat(saved.getValue().getTopic()).isEqualTo("Backend Developer");

        // Câu nền không phải trắc nghiệm: options rỗng, không có đáp án đúng
        assertThat(saved.getValue().getQuestions().get(0).getOptions()).isEmpty();

        ArgumentCaptor<PrepareInterviewRequest> asked = ArgumentCaptor.forClass(PrepareInterviewRequest.class);
        verify(seedService).prepare(any(), asked.capture());
        assertThat(asked.getValue().getJobId()).isEqualTo(JOB_ID);
        assertThat(asked.getValue().getStyle()).isEqualTo(InterviewStyle.TECHNICAL);
        assertThat(asked.getValue().getQuestionCount()).isEqualTo(5);
    }

    @Test
    void keepsAvatarWithoutStyleOnTheAiGeneratedPath() {
        // Arrange: FE không gửi style => giữ hợp đồng cũ, questions rỗng
        givenJob();
        when(sessionRepository.save(any(InterviewSession.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        InterviewSessionResponse response = service.start(candidate(), avatarRequest(null));

        // Assert: không chạm bank, phiên vẫn mở với questionCount theo request để AI service dùng làm trần
        verifyNoInteractions(seedService);
        assertThat(response.getQuestions()).isEmpty();
        assertThat(response.getQuestionCount()).isEqualTo(5);
    }

    @Test
    void opensTheAvatarSessionWhenTheBankCannotSupplyQuestions() {
        // Arrange: JD chưa khai skill / chưa có câu => bank trả 400
        givenJob();
        when(seedService.prepare(anyLong(), any()))
                .thenThrow(new BadRequestException("Chưa có câu hỏi nào cho kỹ năng của tin tuyển dụng này"));
        when(sessionRepository.save(any(InterviewSession.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // Act: lỗi của phần phụ trợ không được chặn buổi phỏng vấn
        InterviewSessionResponse response = service.start(candidate(), avatarRequest(InterviewStyle.BALANCED));

        // Assert
        assertThat(response.getQuestions()).isEmpty();
        verify(sessionRepository).save(any(InterviewSession.class));
    }

    @Test
    void neverTouchesTheBankForMockSessions() {
        // Arrange: MOCK có engine riêng (trắc nghiệm), không dùng bank ESSAY
        givenJob();
        when(aiEngine.generateMockQuestions(any(), any(Integer.class))).thenReturn(List.of());
        when(sessionRepository.save(any(InterviewSession.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        StartInterviewRequest request = new StartInterviewRequest();
        request.setMode(InterviewMode.MOCK);
        request.setJobId(JOB_ID);
        request.setQuestionCount(3);

        // Act
        service.start(candidate(), request);

        // Assert
        verify(seedService, never()).prepare(anyLong(), any());
        verify(aiEngine).generateMockQuestions(any(JobDescription.class), any(Integer.class));
    }

    @Test
    void requiresALatestCvBeforeOpeningAiLiveSession() {
        givenJob();
        when(userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.start(candidate(), aiLiveRequest()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("CV");

        verifyNoInteractions(geminiLiveTokenService);
    }

    @Test
    void storesCvSnapshotAndInterviewContextOnAiLiveSession() {
        givenJob();
        UserCv cv = new UserCv();
        cv.setId(31L);
        when(userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(USER_ID)).thenReturn(Optional.of(cv));
        InterviewContext context = new InterviewContext("vi-VN", 15, 5, "Ứng viên backend.",
                List.of("Java"), List.of(), List.of(), List.of("Spring Boot"), List.of("Java"));
        when(interviewContextService.build(any(), any(), any(Integer.class), nullable(Integer.class)))
                .thenReturn(context);
        when(sessionRepository.save(any(InterviewSession.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        InterviewSessionResponse response = service.start(candidate(), aiLiveRequest());

        assertThat(response.getMode()).isEqualTo(InterviewMode.AI_LIVE);
        assertThat(response.getLiveMaxMinutes()).isEqualTo(15);
        ArgumentCaptor<InterviewSession> saved = ArgumentCaptor.forClass(InterviewSession.class);
        verify(sessionRepository).save(saved.capture());
        assertThat(saved.getValue().getCvId()).isEqualTo(31L);
        assertThat(saved.getValue().getContextJson()).contains("vi-VN").contains("Spring Boot");
    }

    @Test
    void returnsThePackagesLiveMinutesWithTheCreatedSession() {
        givenJob();
        User candidate = candidate();
        candidate.setServicePackage(ServicePackage.builder()
                .features(List.of("5 phút phỏng vấn AI Live")).build());
        UserCv cv = new UserCv();
        when(userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(USER_ID)).thenReturn(Optional.of(cv));
        when(interviewContextService.build(any(), any(), eq(0), eq(5)))
                .thenReturn(new InterviewContext("vi-VN", 5, 0, "", List.of(),
                        List.of(), List.of(), List.of(), List.of()));
        when(sessionRepository.save(any(InterviewSession.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        InterviewSessionResponse response = service.start(candidate, aiLiveRequest());

        assertThat(response.getLiveMaxMinutes()).isEqualTo(5);
    }

    @Test
    void mintingLiveTokenUsesCurrentPackageMinutesEvenForAnOlderSession() throws Exception {
        User candidate = candidate();
        candidate.setServicePackage(ServicePackage.builder()
                .features(List.of("5 phút phỏng vấn AI Live")).build());
        InterviewContext oldContext = new InterviewContext("vi-VN", 15, 0, "", List.of(),
                List.of(), List.of(), List.of(), List.of());
        InterviewSession session = InterviewSession.builder()
                .candidate(candidate).mode(InterviewMode.AI_LIVE)
                .status(InterviewSessionStatus.IN_PROGRESS)
                .contextJson(new ObjectMapper().writeValueAsString(oldContext)).build();
        when(sessionRepository.findById(42L)).thenReturn(Optional.of(session));
        when(interviewContextService.systemInstruction(any(), nullable(String.class), nullable(String.class)))
                .thenReturn("instruction");
        when(geminiLiveTokenService.mint(eq("instruction"), eq(5)))
                .thenReturn(LiveSessionTokenResponse.builder().maxMinutes(5).build());

        LiveSessionTokenResponse response = service.mintLiveToken(candidate, 42L);

        assertThat(response.getMaxMinutes()).isEqualTo(5);
        ArgumentCaptor<InterviewContext> context = ArgumentCaptor.forClass(InterviewContext.class);
        verify(interviewContextService).systemInstruction(
                context.capture(), nullable(String.class), nullable(String.class));
        assertThat(context.getValue().maxMinutes()).isEqualTo(5);
    }

    @Test
    void finishAiLiveSkipsLlmEvaluationWhenAllAnswersAreOffTopic() {
        User candidate = candidate();
        InterviewSession session = InterviewSession.builder()
                .id(77L)
                .candidate(candidate)
                .mode(InterviewMode.AI_LIVE)
                .topic("Backend Developer")
                .status(InterviewSessionStatus.IN_PROGRESS)
                .build();
        InterviewAnswer off1 = InterviewAnswer.builder()
                .session(session).questionIndex(0)
                .question("Hãy giới thiệu kinh nghiệm Java của bạn")
                .answerText("Hôm nay trời có mưa không?")
                .build();
        InterviewAnswer off2 = InterviewAnswer.builder()
                .session(session).questionIndex(1)
                .question("Hãy giới thiệu kinh nghiệm Java của bạn")
                .answerText("Bạn là ai?")
                .build();
        when(sessionRepository.findById(77L)).thenReturn(Optional.of(session));
        when(answerRepository.findBySessionOrderByQuestionIndexAsc(session)).thenReturn(List.of(off1, off2));
        when(reportRepository.findBySession(session)).thenReturn(Optional.empty());
        when(interviewContextService.fallback(anyInt())).thenReturn(
                new InterviewContext("vi-VN", 15, 5, "", List.of(), List.of(), List.of(), List.of(), List.of()));
        when(reportRepository.save(any(InterviewReport.class))).thenAnswer(inv -> {
            InterviewReport r = inv.getArgument(0);
            r.setId(900L);
            return r;
        });

        service.finish(candidate, 77L);

        verifyNoInteractions(aiLiveReportService);
        assertThat(off1.getScore()).isZero();
        assertThat(off1.getFeedback()).isEqualTo(MockInterviewServiceImpl.OFF_TOPIC_ANSWER_FEEDBACK);
        assertThat(off2.getScore()).isZero();
        ArgumentCaptor<InterviewReport> reportCaptor = ArgumentCaptor.forClass(InterviewReport.class);
        verify(reportRepository).save(reportCaptor.capture());
        InterviewReport saved = reportCaptor.getValue();
        assertThat(saved.getOverallScore()).isZero();
        assertThat(saved.getChuyenMon()).isZero();
        assertThat(saved.getRubricVersion()).isEqualTo(AiLiveReportService.OFF_TOPIC_RUBRIC_VERSION);
        assertThat(saved.getImprovements()).contains("2 lượt lệch chủ đề");
    }

    @Test
    void finishAiLiveFiltersOffTopicAnswersAndPassesOffTopicCountToEvaluator() {
        User candidate = candidate();
        InterviewSession session = InterviewSession.builder()
                .id(78L)
                .candidate(candidate)
                .mode(InterviewMode.AI_LIVE)
                .topic("Backend Developer")
                .status(InterviewSessionStatus.IN_PROGRESS)
                .build();
        InterviewAnswer valid = InterviewAnswer.builder()
                .session(session).questionIndex(0)
                .question("Hãy giới thiệu kinh nghiệm Java của bạn")
                .answerText("Tôi có 3 năm làm Java Spring Boot và PostgreSQL cho hệ thống thanh toán.")
                .build();
        InterviewAnswer off = InterviewAnswer.builder()
                .session(session).questionIndex(1)
                .question("Bạn xử lý concurrency thế nào?")
                .answerText("Kể chuyện cười đi")
                .build();
        InterviewContext fallbackCtx = new InterviewContext("vi-VN", 15, 5, "",
                List.of(), List.of(), List.of(), List.of(), List.of());
        when(sessionRepository.findById(78L)).thenReturn(Optional.of(session));
        when(answerRepository.findBySessionOrderByQuestionIndexAsc(session)).thenReturn(List.of(valid, off));
        when(reportRepository.findBySession(session)).thenReturn(Optional.empty());
        when(interviewContextService.fallback(anyInt())).thenReturn(fallbackCtx);
        when(aiLiveReportService.evaluate(eq(fallbackCtx), eq("Backend Developer"), eq(List.of(valid)), eq(1)))
                .thenReturn(new AiLiveReportService.Evaluation(
                        80, 75, 78, 60, 72,
                        "- Nắm chắc Spring Boot",
                        "- Cần tập trung hơn, tránh hỏi lệch chủ đề",
                        Map.of(0, new AiLiveReportService.AnswerFeedback(82, "Trả lời rõ ràng"))));
        when(reportRepository.save(any(InterviewReport.class))).thenAnswer(inv -> {
            InterviewReport r = inv.getArgument(0);
            r.setId(901L);
            return r;
        });

        service.finish(candidate, 78L);

        verify(aiLiveReportService).evaluate(eq(fallbackCtx), eq("Backend Developer"), eq(List.of(valid)), eq(1));
        assertThat(off.getScore()).isZero();
        assertThat(off.getFeedback()).isEqualTo(MockInterviewServiceImpl.OFF_TOPIC_ANSWER_FEEDBACK);
        assertThat(valid.getScore()).isEqualTo(82);
        assertThat(valid.getFeedback()).isEqualTo("Trả lời rõ ràng");
    }

    private static StartInterviewRequest aiLiveRequest() {
        StartInterviewRequest request = new StartInterviewRequest();
        request.setMode(InterviewMode.AI_LIVE);
        request.setJobId(JOB_ID);
        request.setQuestionCount(5);
        return request;
    }

    private static User candidate() {
        User user = new User();
        user.setId(USER_ID);
        return user;
    }

    private void givenJob() {
        JobDescription job = new JobDescription();
        job.setId(JOB_ID);
        job.setTitle("Backend Developer");
        job.setCompanyName("HireMind");
        when(jobRepository.findByIdAndDeletedAtIsNull(JOB_ID)).thenReturn(Optional.of(job));
    }

    private static StartInterviewRequest avatarRequest(InterviewStyle style) {
        StartInterviewRequest request = new StartInterviewRequest();
        request.setMode(InterviewMode.AVATAR);
        request.setJobId(JOB_ID);
        request.setQuestionCount(5);
        request.setStyle(style);
        return request;
    }

    private static InterviewSeedPlanResponse plan(InterviewSeedPlanResponse.Seed... seeds) {
        return InterviewSeedPlanResponse.builder()
                .jobId(JOB_ID)
                .jobTitle("Backend Developer")
                .style(InterviewStyle.TECHNICAL)
                .requested(5)
                .served(seeds.length)
                .questions(List.of(seeds))
                .build();
    }

    private static InterviewSeedPlanResponse.Seed seed(String questionText) {
        return InterviewSeedPlanResponse.Seed.builder().questionText(questionText).build();
    }
}
