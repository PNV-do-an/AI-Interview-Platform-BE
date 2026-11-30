package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.model.dto.request.PrepareInterviewRequest;
import com.aiinterview.platform.model.dto.response.InterviewSeedPlanResponse;
import com.aiinterview.platform.model.entity.JobDescription;
import com.aiinterview.platform.model.entity.PositionCatalog;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.InterviewStyle;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
import com.aiinterview.platform.model.repository.PositionCatalogRepository;
import com.aiinterview.platform.service.interview.InterviewAcquisition;
import com.aiinterview.platform.service.interview.InterviewQuestionPlanner;
import com.aiinterview.platform.service.interview.QuestionBankService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Chương trình phỏng vấn (spec 2026-11-24 §12.3): JD → skill → quota câu → câu nền từ bank,
 * user không chọn skill.
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class InterviewSeedServiceImplTest {

    private static final Long USER_ID = 7L;
    private static final Long JOB_ID = 1L;

    private JobDescriptionRepository jobRepository;
    private PositionCatalogRepository positionCatalogRepository;
    private QuestionBankService questionBankService;
    private InterviewSeedServiceImpl service;

    @BeforeEach
    void setUp() {
        jobRepository = mock(JobDescriptionRepository.class);
        positionCatalogRepository = mock(PositionCatalogRepository.class);
        questionBankService = mock(QuestionBankService.class);
        service = new InterviewSeedServiceImpl(jobRepository, positionCatalogRepository,
                questionBankService, new InterviewQuestionPlanner());
    }

    @Test
    void sharesQuestionsAcrossTheSkillsDeclaredInTheJd() {
        // Arrange: JD 6 câu, khai 2 skill → mỗi skill 3 câu, độ khó suy từ "Fresher"
        givenJob(job("Fresher Backend Developer", "Docker, Spring Boot", "Backend Developer"));
        when(questionBankService.acquireForInterview("Docker", DifficultyLevel.BEGINNER, "en", 3))
                .thenReturn(acquisition("Docker", 11L, 12L, 13L, 14L));
        when(questionBankService.acquireForInterview("Spring Boot", DifficultyLevel.BEGINNER, "en", 3))
                .thenReturn(acquisition("Spring Boot", 21L, 22L));

        // Act
        InterviewSeedPlanResponse plan = service.prepare(USER_ID, request(6, "en", null));

        // Assert: đủ 6 câu, độ khó BEGINNER, hỏi cả hai skill với quota 3/3
        assertThat(plan.getRequested()).isEqualTo(6);
        assertThat(plan.getServed()).isEqualTo(6);
        assertThat(plan.getDifficulty()).isEqualTo(DifficultyLevel.BEGINNER);
        assertThat(plan.getStyle()).isEqualTo(InterviewStyle.BALANCED);
        assertThat(plan.getQuestions()).hasSize(6);
        assertThat(plan.getQuestions()).extracting(InterviewSeedPlanResponse.Seed::getSkillName)
                .containsOnly("Docker", "Spring Boot");
        verify(questionBankService).acquireForInterview("Docker", DifficultyLevel.BEGINNER, "en", 3);
        verify(questionBankService).acquireForInterview("Spring Boot", DifficultyLevel.BEGINNER, "en", 3);
    }

    @Test
    void fallsBackToThePositionCatalogWhenTheJdHasNoRequiredSkills() {
        // Arrange: JD chưa khai kỹ năng, vị trí khớp catalog
        givenJob(job("Backend Developer", null, "Backend Developer"));
        when(positionCatalogRepository.findActiveWithSkills())
                .thenReturn(List.of(catalog("Backend Developer", "Docker")));
        when(questionBankService.acquireForInterview("Docker", DifficultyLevel.INTERMEDIATE, "en", 5))
                .thenReturn(acquisition("Docker", 11L, 12L, 13L, 14L, 15L));

        // Act
        InterviewSeedPlanResponse plan = service.prepare(USER_ID, request(5, "en", InterviewStyle.TECHNICAL));

        // Assert: lấy skill từ catalog, style do user chọn
        assertThat(plan.getServed()).isEqualTo(5);
        assertThat(plan.getStyle()).isEqualTo(InterviewStyle.TECHNICAL);
        verify(questionBankService).acquireForInterview("Docker", DifficultyLevel.INTERMEDIATE, "en", 5);
    }

    @Test
    void rejectsAJobWithoutAnyResolvableSkill() {
        // Arrange: JD không khai kỹ năng và vị trí không có trong catalog
        givenJob(job("Backend Developer", null, "Backend Developer"));
        when(positionCatalogRepository.findActiveWithSkills()).thenReturn(List.of());

        // Act + Assert: 400 thay vì tự đoán skill
        assertThatThrownBy(() -> service.prepare(USER_ID, request(5, "en", null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("kỹ năng");
        verifyNoInteractions(questionBankService);
    }

    @Test
    void failsWhenTheJobDoesNotExist() {
        // Arrange
        when(jobRepository.findByIdAndDeletedAtIsNull(JOB_ID)).thenReturn(Optional.empty());

        // Act + Assert
        assertThatThrownBy(() -> service.prepare(USER_ID, request(5, "en", null)))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(questionBankService);
    }

    private void givenJob(JobDescription job) {
        when(jobRepository.findByIdAndDeletedAtIsNull(JOB_ID)).thenReturn(Optional.of(job));
    }

    private static JobDescription job(String title, String requiredSkills, String position) {
        JobDescription job = JobDescription.builder()
                .title(title)
                .companyName("ACME")
                .requiredSkills(requiredSkills)
                .position(position)
                .build();
        job.setId(JOB_ID);
        return job;
    }

    private static PositionCatalog catalog(String title, String... skillNames) {
        PositionCatalog position = PositionCatalog.builder()
                .title(title)
                .slug("backend-developer")
                .active(true)
                .requiredSkills(new java.util.ArrayList<>())
                .build();
        for (String skillName : skillNames) {
            position.addRequiredSkill(skillName, skillName.toLowerCase());
        }
        return position;
    }

    private static PrepareInterviewRequest request(int questionCount, String language, InterviewStyle style) {
        PrepareInterviewRequest request = new PrepareInterviewRequest();
        request.setJobId(JOB_ID);
        request.setQuestionCount(questionCount);
        request.setLanguage(language);
        request.setStyle(style);
        return request;
    }

    /** Câu nền giả lập với archetype rải đều để quota cắt được nhiều nhóm. */
    private static InterviewAcquisition acquisition(String skillName, Long... ids) {
        QuestionArchetype[] cycle = {
                QuestionArchetype.DEFINITION, QuestionArchetype.COMPARISON, QuestionArchetype.APPLICATION,
                QuestionArchetype.DEBUGGING, QuestionArchetype.TRADE_OFF, QuestionArchetype.SCENARIO
        };
        List<Question> questions = new java.util.ArrayList<>();
        for (int i = 0; i < ids.length; i++) {
            Question question = Question.builder()
                    .questionText("question " + ids[i])
                    .skillTag(skillName)
                    .skillKey(skillName.toLowerCase())
                    .archetype(cycle[i % cycle.length])
                    .build();
            question.setId(ids[i]);
            questions.add(question);
        }
        return new InterviewAcquisition(questions, ids.length, List.of(10L));
    }
}
