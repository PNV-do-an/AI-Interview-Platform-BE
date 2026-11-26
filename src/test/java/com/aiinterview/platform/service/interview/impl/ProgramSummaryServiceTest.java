package com.aiinterview.platform.service.interview.impl;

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
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Nhận xét tổng của program (spec 2026-11-24 §13.3, §13.5, §13.6): stats luôn có, AI chỉ gọi
 * khi đủ 3 câu và dữ liệu mới hơn cache.
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class ProgramSummaryServiceTest {

    private static final long USER_ID = 12L;
    private static final long PROGRAM_ID = 21L;
    private static final long TOPIC_ID = 31L;

    private StudyProgramRepository programRepository;
    private StudyTopicRepository topicRepository;
    private StudyAnswerRepository studyAnswerRepository;
    private QuestionRepository questionRepository;
    private AIQuestionService aiQuestionService;
    private ProgramSummaryServiceImpl service;

    @BeforeEach
    void setUp() {
        programRepository = mock(StudyProgramRepository.class);
        topicRepository = mock(StudyTopicRepository.class);
        studyAnswerRepository = mock(StudyAnswerRepository.class);
        questionRepository = mock(QuestionRepository.class);
        aiQuestionService = mock(AIQuestionService.class);

        service = new ProgramSummaryServiceImpl(programRepository, topicRepository, studyAnswerRepository,
                questionRepository, aiQuestionService, new ObjectMapper(), transactionTemplate());
    }

    @Test
    void returnsStatsWithoutCallingAiWhenThereAreTooFewAnswers() {
        // Arrange: mới trả lời 1 câu
        givenProgram(null, null);
        givenTopic();
        givenAnswers(List.of(answer(1L, "Docker", QuestionArchetype.DEFINITION, 7.0,
                LocalDateTime.of(2026, 11, 20, 9, 0))));

        // Act
        ProgramSummaryResponse response = service.getSummary(USER_ID, PROGRAM_ID);

        // Assert: có stats, không có aiSummary, không gọi AI
        assertThat(response.getStats().getAnswered()).isEqualTo(1);
        assertThat(response.getStats().getAvgScore()).isEqualTo(7.0);
        assertThat(response.getAiSummary()).isNull();
        assertThat(response.getMessage()).contains("3 câu");
        verifyNoInteractions(aiQuestionService);
    }

    @Test
    void usesTheCachedSummaryWhenItIsNewerThanTheLatestAnswer() {
        // Arrange: cache sinh sau câu trả lời cuối
        LocalDateTime answeredAt = LocalDateTime.of(2026, 11, 20, 9, 0);
        LocalDateTime cachedAt = LocalDateTime.of(2026, 11, 21, 9, 0);
        givenProgram("""
                {"level":"INTERMEDIATE","strengths":["Nắm định nghĩa"],
                 "gaps":["Thiếu ví dụ"],"next_steps":[{"skill":"Docker","subtopic":"volumes","reason":"Yếu"}]}
                """, cachedAt);
        givenTopic();
        givenAnswers(List.of(
                answer(1L, "Docker", QuestionArchetype.DEFINITION, 8.0, answeredAt),
                answer(2L, "Docker", QuestionArchetype.APPLICATION, 4.0, answeredAt.plusMinutes(5)),
                answer(3L, "Docker", QuestionArchetype.SCENARIO, 6.0, answeredAt.plusMinutes(10))));

        // Act
        ProgramSummaryResponse response = service.getSummary(USER_ID, PROGRAM_ID);

        // Assert: đọc cache, không gọi AI; stats theo skill/dạng câu vẫn tính từ DB
        verifyNoInteractions(aiQuestionService);
        assertThat(response.getAiSummary().getLevel()).isEqualTo("INTERMEDIATE");
        assertThat(response.getAiSummary().getGeneratedAt()).isEqualTo(cachedAt);
        assertThat(response.getAiSummary().getNextSteps()).hasSize(1);
        assertThat(response.getStats().getAnswered()).isEqualTo(3);
        assertThat(response.getStats().getAvgScore()).isEqualTo(6.0);
        assertThat(response.getStats().getBySkill()).singleElement().satisfies(skill -> {
            assertThat(skill.getSkillName()).isEqualTo("Docker");
            assertThat(skill.getAnswered()).isEqualTo(3);
            assertThat(skill.getAvgScore()).isEqualTo(6.0);
        });
        assertThat(response.getStats().getByArchetype()).hasSize(3);
    }

    @Test
    void callsAiAndCachesTheResultWhenAnswersAreNewerThanTheCache() {
        // Arrange: cache cũ hơn câu trả lời cuối
        LocalDateTime cachedAt = LocalDateTime.of(2026, 11, 18, 9, 0);
        givenProgram("""
                {"level":"BEGINNER","strengths":[],"gaps":["Cũ"],"next_steps":[]}
                """, cachedAt);
        givenTopic();
        givenAnswers(List.of(
                answer(1L, "Docker", QuestionArchetype.DEFINITION, 5.0, LocalDateTime.of(2026, 11, 20, 9, 0)),
                answer(2L, "Docker", QuestionArchetype.APPLICATION, 5.0, LocalDateTime.of(2026, 11, 20, 9, 30)),
                answer(3L, "Docker", QuestionArchetype.TRADE_OFF, 6.0, LocalDateTime.of(2026, 11, 20, 10, 0))));
        when(aiQuestionService.evaluateProgramProgress(any())).thenReturn(new AiProgramSummary(
                "INTERMEDIATE",
                List.of("Nắm định nghĩa"),
                List.of("Docker/volumes còn yếu"),
                List.of(new AiProgramSummary.NextStep("Docker", "volumes", "Điểm áp dụng thấp"))));
        StudyProgram program = program("", cachedAt);
        when(programRepository.findById(PROGRAM_ID)).thenReturn(Optional.of(program));
        when(programRepository.save(any(StudyProgram.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        ProgramSummaryResponse response = service.getSummary(USER_ID, PROGRAM_ID);

        // Assert: AI gọi đúng 1 lần với dữ liệu thật, cache được ghi lại kèm ai_summary_at
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ProgramAnswerSample>> samplesCaptor = ArgumentCaptor.forClass(List.class);
        verify(aiQuestionService).evaluateProgramProgress(samplesCaptor.capture());
        assertThat(samplesCaptor.getValue()).hasSize(3);
        assertThat(samplesCaptor.getValue().get(0).skillName()).isEqualTo("Docker");

        ArgumentCaptor<StudyProgram> programCaptor = ArgumentCaptor.forClass(StudyProgram.class);
        verify(programRepository).save(programCaptor.capture());
        assertThat(programCaptor.getValue().getAiSummary()).contains("INTERMEDIATE").contains("volumes");
        assertThat(programCaptor.getValue().getAiSummaryAt()).isAfter(cachedAt);

        assertThat(response.getAiSummary().getLevel()).isEqualTo("INTERMEDIATE");
        assertThat(response.getAiSummary().getNextSteps()).singleElement()
                .satisfies(step -> assertThat(step.getSubtopicKey()).isEqualTo("volumes"));
        assertThat(response.getAiSummary().getGeneratedAt()).isNotNull();
    }

    @Test
    void keepsStatsWhenTheAiCallFails() {
        // Arrange: AI ném lỗi
        givenProgram(null, null);
        givenTopic();
        givenAnswers(List.of(
                answer(1L, "Docker", QuestionArchetype.DEFINITION, 8.0, LocalDateTime.of(2026, 11, 20, 9, 0)),
                answer(2L, "Docker", QuestionArchetype.APPLICATION, 6.0, LocalDateTime.of(2026, 11, 20, 9, 30)),
                answer(3L, "Docker", QuestionArchetype.SCENARIO, 7.0, LocalDateTime.of(2026, 11, 20, 10, 0))));
        when(aiQuestionService.evaluateProgramProgress(any()))
                .thenThrow(new IllegalStateException("AI timeout"));

        // Act
        ProgramSummaryResponse response = service.getSummary(USER_ID, PROGRAM_ID);

        // Assert: vẫn trả số liệu, chỉ thiếu phần nhận xét
        assertThat(response.getStats().getAnswered()).isEqualTo(3);
        assertThat(response.getAiSummary()).isNull();
        assertThat(response.getMessage()).contains("thử lại");
        verify(programRepository, never()).save(any(StudyProgram.class));
    }

    private void givenProgram(String aiSummary, LocalDateTime aiSummaryAt) {
        StudyProgram program = program(aiSummary, aiSummaryAt);
        when(programRepository.findByIdAndUserId(PROGRAM_ID, USER_ID)).thenReturn(Optional.of(program));
    }

    private StudyProgram program(String aiSummary, LocalDateTime aiSummaryAt) {
        StudyProgram program = StudyProgram.builder()
                .title("Ôn tập - Backend")
                .aiSummary(aiSummary)
                .aiSummaryAt(aiSummaryAt)
                .build();
        program.setId(PROGRAM_ID);
        return program;
    }

    private void givenTopic() {
        StudyProgram program = program(null, null);
        StudyTopic topic = StudyTopic.builder().program(program).title("Docker").skillTag("Docker")
                .totalQuestions(10).build();
        topic.setId(TOPIC_ID);
        when(topicRepository.findByProgramIdOrderByTopicOrderAsc(PROGRAM_ID)).thenReturn(List.of(topic));
    }

    private void givenAnswers(List<StudyAnswer> answers) {
        when(studyAnswerRepository.findByTopicIdInOrderBySubmittedAtAsc(List.of(TOPIC_ID))).thenReturn(answers);
        when(questionRepository.findSubtopicKeysByIds(any())).thenReturn(List.of(
                new QuestionRepository.QuestionSubtopicProjection() {
                    @Override
                    public Long getQuestionId() {
                        return 1L;
                    }

                    @Override
                    public String getSubtopicKey() {
                        return "volumes";
                    }
                }));
    }

    private StudyAnswer answer(Long poolId, String skill, QuestionArchetype archetype,
                               Double score, LocalDateTime submittedAt) {
        Question question = Question.builder()
                .skillTag(skill)
                .archetype(archetype)
                .questionText("question " + poolId)
                .build();
        return StudyAnswer.builder()
                .question(question)
                .poolQuestionId(poolId)
                .score(score)
                .submittedAt(submittedAt)
                .build();
    }

    /** TX thật nhưng transaction manager là mock: callback chạy ngay, commit/rollback không đụng DB. */
    private TransactionTemplate transactionTemplate() {
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus(true));
        return new TransactionTemplate(transactionManager);
    }
}
