package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.model.dto.request.SubmitStudyAnswerRequest;
import com.aiinterview.platform.model.dto.response.AnswerEvaluationResponse;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.entity.StudyAnswer;
import com.aiinterview.platform.model.entity.StudyProgram;
import com.aiinterview.platform.model.entity.StudyTopic;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.model.repository.QuestionRepository;
import com.aiinterview.platform.model.repository.QuestionSetRepository;
import com.aiinterview.platform.model.repository.StudyAnswerRepository;
import com.aiinterview.platform.model.repository.StudyProgramRepository;
import com.aiinterview.platform.model.repository.StudyTopicRepository;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.service.document.CvService;
import com.aiinterview.platform.service.interview.AIQuestionService;
import com.aiinterview.platform.service.interview.ProgramSummaryService;
import com.aiinterview.platform.service.interview.QuestionBankService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Luồng chấm một câu (spec 2026-11-24 §13.2): MCQ chấm local, ESSAY gọi AI, cả hai đều
 * ghi {@code ai_evaluation} + {@code graded_at} để study log còn feedback (D21).
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class AnswerGradingFlowTest {

    private static final long USER_ID = 11L;
    private static final long PROGRAM_ID = 20L;
    private static final long TOPIC_ID = 30L;
    private static final long QUESTION_ID = 40L;
    private static final long POOL_QUESTION_ID = 90L;

    private StudyProgramRepository programRepository;
    private StudyTopicRepository topicRepository;
    private QuestionRepository questionRepository;
    private StudyAnswerRepository studyAnswerRepository;
    private AIQuestionService aiQuestionService;
    private StudyProgramServiceImpl service;

    @BeforeEach
    void setUp() {
        UserCvRepository userCvRepository = mock(UserCvRepository.class);
        programRepository = mock(StudyProgramRepository.class);
        topicRepository = mock(StudyTopicRepository.class);
        questionRepository = mock(QuestionRepository.class);
        QuestionSetRepository questionSetRepository = mock(QuestionSetRepository.class);
        studyAnswerRepository = mock(StudyAnswerRepository.class);
        CvService cvService = mock(CvService.class);
        aiQuestionService = mock(AIQuestionService.class);
        QuestionBankService questionBankService = mock(QuestionBankService.class);
        ProgramSummaryService programSummaryService = mock(ProgramSummaryService.class);

        service = new StudyProgramServiceImpl(userCvRepository, programRepository, topicRepository,
                questionRepository, questionSetRepository, studyAnswerRepository, cvService,
                aiQuestionService, questionBankService, programSummaryService, new ObjectMapper(),
                transactionTemplate());
        setField(service, "questionsPerTopic", 10);
        setField(service, "questionLanguage", "en");
    }

    @Test
    void gradesMultipleChoiceLocallyWithoutCallingAi() {
        // Arrange: câu MCQ có đáp án "B"
        givenTopicAndQuestion(QuestionType.MCQ, "B");
        when(studyAnswerRepository.countByTopicId(TOPIC_ID)).thenReturn(1L);
        when(topicRepository.findByProgramIdOrderByTopicOrderAsc(PROGRAM_ID)).thenReturn(List.of(topic()));
        when(studyAnswerRepository.save(any(StudyAnswer.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        AnswerEvaluationResponse evaluation = service.submitStudyAnswer(USER_ID, TOPIC_ID,
                request("B"));

        // Assert: điểm 10 do chấm local, AI không được gọi, log có ai_evaluation + graded_at
        assertThat(evaluation.getScore()).isEqualTo(10.0);
        assertThat(evaluation.getIsCorrect()).isTrue();
        verify(aiQuestionService, never()).evaluateAnswer(anyString(), any(), any(), anyString());

        StudyAnswer saved = captureSavedAnswer();
        assertThat(saved.getAiEvaluation()).contains("Chính xác");
        assertThat(saved.getGradedAt()).isNotNull();
        assertThat(saved.getScore()).isEqualTo(10.0);
        assertThat(saved.getAttemptCount()).isEqualTo(1);
    }

    @Test
    void marksAWrongMultipleChoiceAnswerAsIncorrect() {
        // Arrange: user chọn "A" trong khi đáp án là "B"
        givenTopicAndQuestion(QuestionType.MCQ, "B");
        when(studyAnswerRepository.countByTopicId(TOPIC_ID)).thenReturn(1L);
        when(topicRepository.findByProgramIdOrderByTopicOrderAsc(PROGRAM_ID)).thenReturn(List.of(topic()));
        when(studyAnswerRepository.save(any(StudyAnswer.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        AnswerEvaluationResponse evaluation = service.submitStudyAnswer(USER_ID, TOPIC_ID, request("A"));

        // Assert
        assertThat(evaluation.getScore()).isZero();
        assertThat(evaluation.getIsCorrect()).isFalse();
        assertThat(evaluation.getFeedback()).contains("B");
        verify(aiQuestionService, never()).evaluateAnswer(anyString(), any(), any(), anyString());
    }

    @Test
    void sendsEssayToAiAndPersistsTheWholeEvaluation() {
        // Arrange: câu tự luận, AI trả feedback + model answer
        givenTopicAndQuestion(QuestionType.ESSAY, null);
        when(studyAnswerRepository.countByTopicId(TOPIC_ID)).thenReturn(1L);
        when(topicRepository.findByProgramIdOrderByTopicOrderAsc(PROGRAM_ID)).thenReturn(List.of(topic()));
        when(studyAnswerRepository.save(any(StudyAnswer.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(aiQuestionService.evaluateAnswer(eq(QuestionArchetype.DEFINITION), eq("Docker là gì?"),
                isNull(), eq("Giải thích đáp án"), eq("Câu trả lời tự luận")))
                .thenReturn(AnswerEvaluationResponse.builder()
                        .score(7.5)
                        .isCorrect(true)
                        .feedback("Thiếu ví dụ thực tế")
                        .modelAnswer("Mẫu trả lời")
                        .strengths(List.of("Nêu đúng định nghĩa"))
                        .improvements(List.of("Bổ sung ví dụ"))
                        .build());

        // Act
        AnswerEvaluationResponse evaluation = service.submitStudyAnswer(USER_ID, TOPIC_ID,
                request("Câu trả lời tự luận"));

        // Assert: AI chỉ gọi 1 lần cho ESSAY, kết quả chấm được lưu nguyên vẹn dạng JSON
        verify(aiQuestionService).evaluateAnswer(QuestionArchetype.DEFINITION, "Docker là gì?",
                null, "Giải thích đáp án", "Câu trả lời tự luận");
        assertThat(evaluation.getScore()).isEqualTo(7.5);

        StudyAnswer saved = captureSavedAnswer();
        assertThat(saved.getAiEvaluation())
                .contains("Thiếu ví dụ thực tế")
                .contains("Mẫu trả lời")
                .contains("Bổ sung ví dụ");
        assertThat(saved.getGradedAt()).isNotNull();
        assertThat(saved.getPoolQuestionId()).isEqualTo(POOL_QUESTION_ID);
    }

    private void givenTopicAndQuestion(QuestionType type, String correctAnswer) {
        User user = User.builder().build();
        user.setId(USER_ID);
        StudyProgram program = StudyProgram.builder().user(user).title("Ôn tập - Backend").build();
        program.setId(PROGRAM_ID);
        StudyTopic topic = StudyTopic.builder().program(program).title("Docker").totalQuestions(1).build();
        topic.setId(TOPIC_ID);

        Question question = Question.builder()
                .topic(topic)
                .skillTag("Docker")
                .questionType(type)
                .questionText("Docker là gì?")
                .correctAnswer(correctAnswer)
                .explanation("Giải thích đáp án")
                .archetype(QuestionArchetype.DEFINITION)
                .poolQuestionId(POOL_QUESTION_ID)
                .build();
        question.setId(QUESTION_ID);

        when(topicRepository.findById(TOPIC_ID)).thenReturn(Optional.of(topic));
        when(questionRepository.findByIdAndTopicId(QUESTION_ID, TOPIC_ID)).thenReturn(Optional.of(question));
        when(studyAnswerRepository.findByTopicIdAndQuestionId(TOPIC_ID, QUESTION_ID)).thenReturn(Optional.empty());
        when(programRepository.save(any(StudyProgram.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private StudyTopic topic() {
        User user = User.builder().build();
        user.setId(USER_ID);
        StudyProgram program = StudyProgram.builder().user(user).title("Ôn tập - Backend").totalTopics(1).build();
        program.setId(PROGRAM_ID);
        StudyTopic topic = StudyTopic.builder().program(program).title("Docker").totalQuestions(1).build();
        topic.setId(TOPIC_ID);
        return topic;
    }

    private StudyAnswer captureSavedAnswer() {
        ArgumentCaptor<StudyAnswer> captor = ArgumentCaptor.forClass(StudyAnswer.class);
        verify(studyAnswerRepository).save(captor.capture());
        return captor.getValue();
    }

    private SubmitStudyAnswerRequest request(String answer) {
        SubmitStudyAnswerRequest request = new SubmitStudyAnswerRequest();
        request.setQuestionId(QUESTION_ID);
        request.setAnswer(answer);
        return request;
    }

    /** TX thật nhưng transaction manager là mock: callback chạy ngay, commit/rollback không đụng DB. */
    private TransactionTemplate transactionTemplate() {
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus(true));
        return new TransactionTemplate(transactionManager);
    }

    private void setField(Object target, String name, Object value) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Không set được field " + name, e);
        }
    }
}
