package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.model.dto.request.GenerateProgramRequest;
import com.aiinterview.platform.model.dto.response.CvParseResponse;
import com.aiinterview.platform.model.dto.response.StudyProgramResponse;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.entity.QuestionSet;
import com.aiinterview.platform.model.entity.StudyProgram;
import com.aiinterview.platform.model.entity.StudyTopic;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.entity.UserCv;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.ProgramType;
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
import com.aiinterview.platform.service.interview.AcquireResult;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Luồng vào study program (spec 2026-11-24 §7.10): skill do user chọn quyết định topic,
 * topic phải ghi {@code set_id} của bộ vừa cấp và bản copy giữ nguyên {@code archetype}.
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class StudyProgramServiceImplTest {

    private static final long USER_ID = 3L;

    private UserCvRepository userCvRepository;
    private StudyProgramRepository programRepository;
    private StudyTopicRepository topicRepository;
    private QuestionRepository questionRepository;
    private QuestionSetRepository questionSetRepository;
    private StudyAnswerRepository studyAnswerRepository;
    private CvService cvService;
    private AIQuestionService aiQuestionService;
    private QuestionBankService questionBankService;
    private StudyProgramServiceImpl service;

    private User user;

    @BeforeEach
    void setUp() {
        userCvRepository = mock(UserCvRepository.class);
        programRepository = mock(StudyProgramRepository.class);
        topicRepository = mock(StudyTopicRepository.class);
        questionRepository = mock(QuestionRepository.class);
        questionSetRepository = mock(QuestionSetRepository.class);
        studyAnswerRepository = mock(StudyAnswerRepository.class);
        cvService = mock(CvService.class);
        aiQuestionService = mock(AIQuestionService.class);
        questionBankService = mock(QuestionBankService.class);

        service = new StudyProgramServiceImpl(userCvRepository, programRepository, topicRepository,
                questionRepository, questionSetRepository, studyAnswerRepository, cvService,
                aiQuestionService, questionBankService, mock(ProgramSummaryService.class), new ObjectMapper(),
                transactionTemplate());
        setField(service, "questionsPerTopic", 10);
        setField(service, "questionLanguage", "en");

        user = User.builder().build();
        user.setId(USER_ID);
    }

    @Test
    void writesTheServedSetOnTheTopicAndKeepsTheCopyArchetype() {
        // Arrange: user chọn 1 skill, cell cấp 2 câu từ bộ 10
        givenCvWithPosition("Backend Developer");
        when(programRepository.save(any(StudyProgram.class))).thenAnswer(invocation -> {
            StudyProgram program = invocation.getArgument(0);
            if (program.getId() == null) {
                program.setId(50L);
            }
            return program;
        });
        when(questionSetRepository.findById(10L)).thenReturn(Optional.of(savedSet(10L, "Networking basics")));
        when(questionBankService.acquire(anyString(), anyString(), any(), any(), anyString(), anyInt(), anyLong()))
                .thenReturn(new AcquireResult(List.of(copy(1L, QuestionArchetype.DEFINITION),
                        copy(2L, QuestionArchetype.SCENARIO)), 10, 10L));
        when(topicRepository.save(any(StudyTopic.class))).thenAnswer(invocation -> {
            StudyTopic topic = invocation.getArgument(0);
            topic.setId(70L);
            return topic;
        });
        when(questionRepository.saveAll(any())).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        StudyProgramResponse response = service.generateProgram(user, request(selection("Docker", DifficultyLevel.BEGINNER)));

        // Assert: topic gắn đúng bộ, tiêu đề ghép skill + theme, copy giữ archetype và content_key NULL
        ArgumentCaptor<StudyTopic> topicCaptor = ArgumentCaptor.forClass(StudyTopic.class);
        verify(topicRepository).save(topicCaptor.capture());
        StudyTopic topic = topicCaptor.getValue();
        assertThat(topic.getSet()).isNotNull();
        assertThat(topic.getSet().getId()).isEqualTo(10L);
        assertThat(topic.getSkillTag()).isEqualTo("Docker");
        assertThat(topic.getDifficulty()).isEqualTo(DifficultyLevel.BEGINNER);
        assertThat(topic.getTitle()).isEqualTo("Docker · Networking basics");
        assertThat(topic.getTotalQuestions()).isEqualTo(2);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Question>> copyCaptor = ArgumentCaptor.forClass(List.class);
        verify(questionRepository).saveAll(copyCaptor.capture());
        assertThat(copyCaptor.getValue()).allSatisfy(question -> {
            assertThat(question.getTopic()).isSameAs(topic);
            assertThat(question.getContentKey()).isNull();
            assertThat(question.getArchetype()).isIn(QuestionArchetype.DEFINITION, QuestionArchetype.SCENARIO);
        });
        assertThat(response.getTotalTopics()).isEqualTo(1);
    }

    @Test
    void mergesDuplicateSkillsAndKeepsTheHigherDifficulty() {
        // Arrange: cùng một skill sau normalize, level khác nhau
        givenCvWithPosition("Backend Developer");
        when(programRepository.save(any(StudyProgram.class))).thenAnswer(invocation -> {
            StudyProgram program = invocation.getArgument(0);
            program.setId(50L);
            return program;
        });
        when(questionBankService.acquire(anyString(), anyString(), any(), any(), anyString(), anyInt(), anyLong()))
                .thenReturn(AcquireResult.empty(10));
        when(topicRepository.save(any(StudyTopic.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        StudyProgramResponse response = service.generateProgram(user, request(
                selection("Docker", DifficultyLevel.BEGINNER), selection(" docker ", DifficultyLevel.ADVANCED)));

        // Assert: 1 topic, difficulty lấy mức cao hơn
        assertThat(response.getTotalTopics()).isEqualTo(1);
        verify(questionBankService).acquire(anyString(), eq("Docker"), eq(DifficultyLevel.ADVANCED),
                eq(QuestionType.ESSAY), eq("en"), anyInt(), eq(USER_ID));
    }

    @Test
    void rejectsAnEmptySkillSelection() {
        // Arrange: không chọn skill nào
        givenCvWithPosition("Backend Developer");

        // Act + Assert: 400 trước khi ghi bất cứ gì
        assertThatThrownBy(() -> service.generateProgram(user, request()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("kỹ năng");
        verifyNoInteractions(programRepository, topicRepository, questionBankService);
    }

    @Test
    void rejectsMoreThanFiveSkills() {
        // Arrange: 6 skill khác nhau
        givenCvWithPosition("Backend Developer");
        List<GenerateProgramRequest.SkillSelection> skills = new ArrayList<>();
        for (String name : List.of("Docker", "Kubernetes", "Redis", "PostgreSQL", "Kafka", "RabbitMQ")) {
            skills.add(selection(name, DifficultyLevel.INTERMEDIATE));
        }

        // Act + Assert
        assertThatThrownBy(() -> service.generateProgram(user, request(skills.toArray(new GenerateProgramRequest.SkillSelection[0]))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("5");
        verify(questionBankService, never()).acquire(anyString(), anyString(), any(), any(), anyString(), anyInt(), anyLong());
    }

    private void givenCvWithPosition(String position) {
        UserCv cv = UserCv.builder().user(user).fileName("cv.pdf").build();
        cv.setId(9L);
        when(userCvRepository.findByUserId(USER_ID)).thenReturn(Optional.of(cv));
        CvParseResponse cvData = CvParseResponse.builder().targetPosition(position).build();
        when(cvService.getCv(USER_ID)).thenReturn(cvData);
    }

    private GenerateProgramRequest request(GenerateProgramRequest.SkillSelection... skills) {
        GenerateProgramRequest request = new GenerateProgramRequest();
        request.setProgramType(ProgramType.STUDY);
        request.setSkills(List.of(skills));
        return request;
    }

    private GenerateProgramRequest.SkillSelection selection(String name, DifficultyLevel difficulty) {
        GenerateProgramRequest.SkillSelection selection = new GenerateProgramRequest.SkillSelection();
        selection.setSkillName(name);
        selection.setDifficulty(difficulty);
        return selection;
    }

    private QuestionSet savedSet(Long id, String theme) {
        QuestionSet set = QuestionSet.builder().setName("Basic Docker 1").theme(theme).build();
        set.setId(id);
        return set;
    }

    // Bản copy do pool tạo: topic/set/content_key NULL, giữ archetype và pool_question_id.
    private Question copy(Long poolId, QuestionArchetype archetype) {
        Question question = Question.builder()
                .skillTag("Docker")
                .skillKey("docker")
                .questionText("question " + poolId)
                .archetype(archetype)
                .poolQuestionId(poolId)
                .build();
        assertThat(question.getContentKey()).isNull();
        return question;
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
