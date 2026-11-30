package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.model.dto.request.PrepareInterviewRequest;
import com.aiinterview.platform.model.dto.request.StartInterviewRequest;
import com.aiinterview.platform.model.dto.response.InterviewSeedPlanResponse;
import com.aiinterview.platform.model.dto.response.InterviewSessionResponse;
import com.aiinterview.platform.model.dto.response.QuizQuestionResponse;
import com.aiinterview.platform.model.entity.InterviewSession;
import com.aiinterview.platform.model.entity.JobDescription;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.enums.InterviewMode;
import com.aiinterview.platform.model.enums.InterviewStyle;
import com.aiinterview.platform.model.repository.InterviewAnswerRepository;
import com.aiinterview.platform.model.repository.InterviewReportRepository;
import com.aiinterview.platform.model.repository.InterviewSessionRepository;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
import com.aiinterview.platform.service.ai.AvatarReportEvaluator;
import com.aiinterview.platform.service.ai.InterviewAiEngine;
import com.aiinterview.platform.service.interview.InterviewSeedService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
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
    private final InterviewAnswerRepository answerRepository = mock(InterviewAnswerRepository.class);
    private final InterviewReportRepository reportRepository = mock(InterviewReportRepository.class);
    private final JobDescriptionRepository jobRepository = mock(JobDescriptionRepository.class);
    private final InterviewAiEngine aiEngine = mock(InterviewAiEngine.class);
    private final AvatarReportEvaluator avatarReportEvaluator = mock(AvatarReportEvaluator.class);
    private final InterviewSeedService seedService = mock(InterviewSeedService.class);

    private final MockInterviewServiceImpl service = new MockInterviewServiceImpl(
            sessionRepository, answerRepository, reportRepository, jobRepository, aiEngine,
            avatarReportEvaluator, seedService,
            mock(PlatformTransactionManager.class));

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
