package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.config.StudyQuestionSetProperties;
import com.aiinterview.platform.model.dto.PendingSet;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.entity.QuestionSet;
import com.aiinterview.platform.model.entity.SkillSubtopic;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.model.repository.QuestionRepository;
import com.aiinterview.platform.model.repository.QuestionSetRepository;
import com.aiinterview.platform.model.repository.SkillSubtopicRepository;
import com.aiinterview.platform.service.interview.AcquireResult;
import com.aiinterview.platform.service.interview.QuestionSetRotationService;
import com.aiinterview.platform.service.interview.QuestionSetService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Ghép chọn câu với sinh bộ (spec 2026-11-24 §7.2, §7.3): cấp từ cell trước, chỉ gọi AI khi
 * cell còn chỗ và vẫn thiếu câu.
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class QuestionPoolServiceImplTest {

    private static final String SKILL = "Docker";
    private static final String SKILL_KEY = "docker";
    private static final long USER_ID = 7L;

    private QuestionRepository questionRepository;
    private QuestionSetRepository questionSetRepository;
    private SkillSubtopicRepository skillSubtopicRepository;
    private QuestionSetService questionSetService;
    private QuestionSetRotationService rotationService;
    private StudyQuestionSetProperties properties;
    private QuestionPoolServiceImpl service;

    @BeforeEach
    void setUp() {
        questionRepository = mock(QuestionRepository.class);
        questionSetRepository = mock(QuestionSetRepository.class);
        skillSubtopicRepository = mock(SkillSubtopicRepository.class);
        questionSetService = mock(QuestionSetService.class);
        rotationService = mock(QuestionSetRotationService.class);

        properties = new StudyQuestionSetProperties();
        properties.setTargetSize(10);
        properties.setMaxTargetSize(20);
        properties.setExistingTextLimit(30);
        properties.setAutoCreate(true);
        properties.setMaxSetsPerCell(8);

        service = new QuestionPoolServiceImpl(questionRepository, questionSetRepository,
                skillSubtopicRepository, questionSetService, rotationService, properties);
    }

    @Test
    void skipsTheCellWhenNothingIsNeeded() {
        // Arrange: buổi học không cần câu nào

        // Act
        AcquireResult result = service.acquire("Backend", SKILL, DifficultyLevel.BEGINNER,
                QuestionType.ESSAY, "en", 0, USER_ID);

        // Assert: trả rỗng, không chạm DB/AI
        assertThat(result.questions()).isEmpty();
        assertThat(result.served()).isZero();
        verifyNoInteractions(rotationService, questionSetService);
    }

    @Test
    void servesFromTheCellWithoutCallingAi() {
        // Arrange: cell đã có đủ 5 câu
        givenSelection(List.of(poolQuestion(1L), poolQuestion(2L), poolQuestion(3L),
                poolQuestion(4L), poolQuestion(5L)), List.of(10L));

        // Act
        AcquireResult result = service.acquire("Backend", SKILL, DifficultyLevel.BEGINNER,
                QuestionType.ESSAY, "en", 5, USER_ID);

        // Assert: đủ câu, không sinh bộ mới, bản copy không mang content_key của câu gốc
        assertThat(result.served()).isEqualTo(5);
        assertThat(result.setId()).isEqualTo(10L);
        assertThat(result.questions()).allSatisfy(question -> {
            assertThat(question.getId()).isNull();
            assertThat(question.getContentKey()).isNull();
            assertThat(question.getSet()).isNull();
            assertThat(question.getPoolQuestionId()).isNotNull();
        });
        verifyNoInteractions(questionSetService);
        verify(rotationService).markServed(USER_ID, List.of(10L));
    }

    @Test
    void generatesOneSetWhenTheCellIsShortAndStillUnderTheCeiling() {
        // Arrange: cell chỉ cấp được 3 câu, cần 10, cell mới có 1 bộ
        givenSelection(List.of(poolQuestion(1L), poolQuestion(2L), poolQuestion(3L)), List.of(10L));
        when(rotationService.usableSetCount(SKILL_KEY, DifficultyLevel.BEGINNER, QuestionType.ESSAY, "en"))
                .thenReturn(1L);
        givenGeneratedSet(20L, 10);

        // Act
        AcquireResult result = service.acquire("Backend", SKILL, DifficultyLevel.BEGINNER,
                QuestionType.ESSAY, "en", 10, USER_ID);

        // Assert: bù đủ 10 câu từ bộ mới, bộ mới được ghi usage
        assertThat(result.served()).isEqualTo(10);
        verify(questionSetService).generate(any());
        verify(rotationService).markServed(USER_ID, List.of(20L, 10L));
    }

    @Test
    void servesLessThanRequestedWhenTheCellReachedTheCeiling() {
        // Arrange: cell đã đạt trần 8 bộ, chỉ cấp được 3 câu
        givenSelection(List.of(poolQuestion(1L), poolQuestion(2L), poolQuestion(3L)), List.of(10L));
        when(rotationService.usableSetCount(SKILL_KEY, DifficultyLevel.BEGINNER, QuestionType.ESSAY, "en"))
                .thenReturn(8L);

        // Act
        AcquireResult result = service.acquire("Backend", SKILL, DifficultyLevel.BEGINNER,
                QuestionType.ESSAY, "en", 10, USER_ID);

        // Assert: không sinh thêm bộ, served < requested để admin bù (§7.4)
        assertThat(result.served()).isEqualTo(3);
        assertThat(result.requested()).isEqualTo(10);
        verify(questionSetService, never()).generate(any());
    }

    private void givenSelection(List<Question> questions, List<Long> setIds) {
        when(rotationService.select(anyString(), any(), any(), anyString(), anyInt(), anyLong()))
                .thenReturn(new QuestionSetRotationService.Selection(questions, setIds));
    }

    private void givenGeneratedSet(Long setId, int questionCount) {
        SkillSubtopic subtopic = SkillSubtopic.builder().subtopicKey("networking").build();
        subtopic.setId(5L);
        QuestionSet set = QuestionSet.builder().setName("Basic Docker 9").subtopic(subtopic).build();
        set.setId(setId);

        List<Question> questions = new ArrayList<>();
        for (long i = 0; i < questionCount; i++) {
            Question question = poolQuestion(100L + i);
            question.setSet(set);
            questions.add(question);
        }
        when(questionSetService.generate(any())).thenReturn(new PendingSet(set, questions));
        when(questionSetRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(questionRepository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static Question poolQuestion(Long id) {
        Question question = Question.builder()
                .skillTag(SKILL)
                .skillKey(SKILL_KEY)
                .questionText("question " + id)
                .build();
        question.setId(id);
        return question;
    }
}
