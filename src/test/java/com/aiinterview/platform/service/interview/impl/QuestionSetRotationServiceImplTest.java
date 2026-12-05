package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.entity.QuestionSet;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.entity.UserSetUsage;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionReviewStatus;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.model.repository.QuestionRepository;
import com.aiinterview.platform.model.repository.QuestionSetRepository;
import com.aiinterview.platform.model.repository.StudyAnswerRepository;
import com.aiinterview.platform.model.repository.UserRepository;
import com.aiinterview.platform.model.repository.UserSetUsageRepository;
import com.aiinterview.platform.service.interview.QuestionSetRotationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Chọn câu trong cell (spec 2026-11-24 §7.3): ưu tiên bộ chưa nhận, bù bộ kế tiếp khi thiếu,
 * bỏ câu user đã làm, và chỉ đếm bộ còn câu phục vụ được.
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class QuestionSetRotationServiceImplTest {

    private static final String SKILL = "docker";
    private static final String LANGUAGE = "en";
    private static final long USER_ID = 7L;

    private QuestionSetRepository questionSetRepository;
    private QuestionRepository questionRepository;
    private UserSetUsageRepository userSetUsageRepository;
    private StudyAnswerRepository studyAnswerRepository;
    private UserRepository userRepository;
    private QuestionSetRotationServiceImpl service;

    @BeforeEach
    void setUp() {
        questionSetRepository = mock(QuestionSetRepository.class);
        questionRepository = mock(QuestionRepository.class);
        userSetUsageRepository = mock(UserSetUsageRepository.class);
        studyAnswerRepository = mock(StudyAnswerRepository.class);
        userRepository = mock(UserRepository.class);
        service = new QuestionSetRotationServiceImpl(questionSetRepository, questionRepository,
                userSetUsageRepository, studyAnswerRepository, userRepository);
        when(studyAnswerRepository.findAnsweredPoolQuestionIds(USER_ID)).thenReturn(List.of());
    }

    @Test
    void prefersASetTheUserHasNeverReceived() {
        // Arrange: bộ 2 đã cấp cho user, bộ 1 thì chưa
        QuestionSet first = set(1L, 3);
        QuestionSet second = set(2L, 0);
        givenCell(first, second);
        givenQuestions(1L, question(11L, first));
        givenQuestions(2L, question(21L, second));
        when(userSetUsageRepository.findByUserId(USER_ID)).thenReturn(List.of(usage(second)));

        // Act
        QuestionSetRotationService.Selection selection = service.select(
                SKILL, DifficultyLevel.BEGINNER, QuestionType.ESSAY, LANGUAGE, 1, USER_ID);

        // Assert: lấy câu của bộ chưa dùng, không phải bộ đã cấp
        assertThat(selection.questions()).extracting(Question::getId).containsExactly(11L);
        assertThat(selection.setIds()).containsExactly(1L);
    }

    @Test
    void topsUpFromTheNextSetToReachTheRequestedCount() {
        // Arrange: bộ 1 chỉ còn 1 câu phục vụ được, cần 3 câu
        QuestionSet first = set(1L, 0);
        QuestionSet second = set(2L, 0);
        givenCell(first, second);
        givenQuestions(1L, question(11L, first));
        givenQuestions(2L, question(21L, second), question(22L, second), question(23L, second));

        // Act
        QuestionSetRotationService.Selection selection = service.select(
                SKILL, DifficultyLevel.BEGINNER, QuestionType.ESSAY, LANGUAGE, 3, USER_ID);

        // Assert: đủ 3 câu lấy từ 2 bộ (served == requested dù bộ đầu thiếu)
        assertThat(selection.questions()).extracting(Question::getId).containsExactly(11L, 21L, 22L);
        assertThat(selection.setIds()).containsExactly(1L, 2L);
    }

    @Test
    void skipsQuestionsTheUserAlreadyAnswered() {
        // Arrange: user đã làm câu 11
        QuestionSet first = set(1L, 0);
        givenCell(first);
        givenQuestions(1L, question(11L, first), question(12L, first));
        when(studyAnswerRepository.findAnsweredPoolQuestionIds(USER_ID)).thenReturn(List.of(11L));

        // Act
        QuestionSetRotationService.Selection selection = service.select(
                SKILL, DifficultyLevel.BEGINNER, QuestionType.ESSAY, LANGUAGE, 1, USER_ID);

        // Assert: cấp câu 12 thay vì cấp lại câu đã làm
        assertThat(selection.questions()).extracting(Question::getId).containsExactly(12L);
    }

    @Test
    void countsOnlySetsThatStillHaveAQuestionToServe() {
        // Arrange: bộ 1 bị REJECTED toàn bộ, bộ 2 còn 3 câu
        givenCell(set(1L, 0), set(2L, 0));
        when(questionRepository.countBySetIdAndReviewStatusNot(1L, QuestionReviewStatus.REJECTED)).thenReturn(0L);
        when(questionRepository.countBySetIdAndReviewStatusNot(2L, QuestionReviewStatus.REJECTED)).thenReturn(3L);

        // Act
        long usable = service.usableSetCount(SKILL, DifficultyLevel.BEGINNER, QuestionType.ESSAY, LANGUAGE);

        // Assert: bộ chết không được tính, nếu không cell "đầy" mà vẫn không cấp được câu
        assertThat(usable).isEqualTo(1L);
    }

    @Test
    void ordersServedSetsByTheOldestAvailability() {
        // Arrange: cả 2 bộ đã cấp; bộ 2 hết cooldown sớm hơn
        QuestionSet first = set(1L, 0);
        QuestionSet second = set(2L, 0);
        givenCell(first, second);
        givenQuestions(1L, question(11L, first));
        givenQuestions(2L, question(21L, second));
        LocalDateTime now = LocalDateTime.now();
        when(userSetUsageRepository.findByUserId(USER_ID)).thenReturn(List.of(
                usage(first, now),
                usage(second, now.minusDays(10))));

        // Act
        QuestionSetRotationService.Selection selection = service.select(
                SKILL, DifficultyLevel.BEGINNER, QuestionType.ESSAY, LANGUAGE, 1, USER_ID);

        // Assert: bộ hết hạn lâu hơn được cấp trước
        assertThat(selection.setIds()).containsExactly(2L);
    }

    @Test
    void marksUsageAsInProgressWhenServing() {
        // Arrange: user đã nhận bộ 2 trước đó và cooldown đã hết hạn
        QuestionSet second = set(2L, 4);
        UserSetUsage existing = usage(second, LocalDateTime.now().minusDays(2));
        existing.setUseCount(1);
        when(userSetUsageRepository.findByUserIdAndSetId(USER_ID, 2L)).thenReturn(Optional.of(existing));
        when(questionSetRepository.findById(2L)).thenReturn(Optional.of(second));
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(mock(User.class)));

        // Act
        service.markServed(USER_ID, List.of(2L));

        // Assert: đang làm dở nên available_at = NULL, use_count + 1
        ArgumentCaptor<UserSetUsage> captor = ArgumentCaptor.forClass(UserSetUsage.class);
        verify(userSetUsageRepository).save(captor.capture());
        assertThat(captor.getValue().getAvailableAt()).isNull();
        assertThat(captor.getValue().getUseCount()).isEqualTo(2);
        assertThat(captor.getValue().getLastUsedAt()).isNotNull();
        assertThat(second.getTimesUsed()).isEqualTo(5);
    }

    @Test
    void recordsNothingWhenNoQuestionWasServed() {
        // Arrange: cell chưa có bộ nào
        when(questionSetRepository.findBySkillKeyAndDifficultyAndQuestionTypeAndLanguageOrderByIdAsc(
                anyString(), any(), any(), anyString())).thenReturn(List.of());

        // Act
        QuestionSetRotationService.Selection selection = service.select(
                SKILL, DifficultyLevel.BEGINNER, QuestionType.ESSAY, LANGUAGE, 5, USER_ID);

        // Assert: không gọi AI, không đọc câu, không ghi usage
        assertThat(selection.questions()).isEmpty();
        assertThat(selection.setIds()).isEmpty();
        verify(questionRepository, never()).findBySetIdAndReviewStatusNotOrderByArchetypeAscIdAsc(anyLong(), any());
        verify(userSetUsageRepository, never()).save(any(UserSetUsage.class));
    }

    private void givenCell(QuestionSet... sets) {
        when(questionSetRepository.findBySkillKeyAndDifficultyAndQuestionTypeAndLanguageOrderByIdAsc(
                eq(SKILL), any(), any(), eq(LANGUAGE))).thenReturn(List.of(sets));
    }

    private void givenQuestions(Long setId, Question... questions) {
        when(questionRepository.findBySetIdAndReviewStatusNotOrderByArchetypeAscIdAsc(
                eq(setId), eq(QuestionReviewStatus.REJECTED))).thenReturn(List.of(questions));
    }

    private static QuestionSet set(Long id, int timesUsed) {
        QuestionSet set = QuestionSet.builder().timesUsed(timesUsed).build();
        set.setId(id);
        return set;
    }

    private static Question question(Long id, QuestionSet set) {
        Question question = Question.builder().set(set).questionText("question " + id).build();
        question.setId(id);
        return question;
    }

    private static UserSetUsage usage(QuestionSet set) {
        return usage(set, null);
    }

    private static UserSetUsage usage(QuestionSet set, LocalDateTime availableAt) {
        return UserSetUsage.builder()
                .set(set)
                .useCount(1)
                .lastUsedAt(LocalDateTime.now().minusDays(5))
                .availableAt(availableAt)
                .build();
    }
}
