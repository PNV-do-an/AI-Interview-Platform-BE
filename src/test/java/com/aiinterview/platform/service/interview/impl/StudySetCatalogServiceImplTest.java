package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.model.dto.request.CreateQuestionSetRequest;
import com.aiinterview.platform.model.dto.response.StudyQuestionSetResponse;
import com.aiinterview.platform.model.dto.response.StudySubtopicResponse;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.entity.QuestionSet;
import com.aiinterview.platform.model.entity.SkillSubtopic;
import com.aiinterview.platform.model.entity.UserSetUsage;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionReviewStatus;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.model.enums.StudySetStatus;
import com.aiinterview.platform.model.enums.SubtopicSource;
import com.aiinterview.platform.model.enums.SubtopicStatus;
import com.aiinterview.platform.model.repository.QuestionRepository;
import com.aiinterview.platform.model.repository.QuestionSetRepository;
import com.aiinterview.platform.model.repository.SkillSubtopicRepository;
import com.aiinterview.platform.model.repository.StudyAnswerRepository;
import com.aiinterview.platform.model.repository.UserSetUsageRepository;
import com.aiinterview.platform.service.interview.QuestionBankService;
import com.aiinterview.platform.service.interview.QuestionSetRotationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Màn "user chọn bộ" (spec 2026-11-24 §7.3 bổ sung): danh sách subtopic, danh sách bộ kèm trạng thái
 * học của user, và tạo bộ theo form.
 *
 * <p>Điểm cần khoá: thứ tự bộ trả về **phải** trùng thứ tự rotation, và trạng thái COMPLETED chỉ
 * đúng khi user đã trả lời hết số câu dùng được — hai chỗ này quyết định user thấy gì trên màn chọn.</p>
 */
class StudySetCatalogServiceImplTest {

    private static final String SKILL = "Node JS";
    private static final String SKILL_KEY = "node.js";
    private static final long USER_ID = 7L;

    private QuestionSetRepository questionSetRepository;
    private QuestionRepository questionRepository;
    private SkillSubtopicRepository skillSubtopicRepository;
    private StudyAnswerRepository studyAnswerRepository;
    private UserSetUsageRepository userSetUsageRepository;
    private QuestionSetRotationService rotationService;
    private QuestionBankService questionBankService;
    private StudySetCatalogServiceImpl service;

    @BeforeEach
    void setUp() {
        questionSetRepository = mock(QuestionSetRepository.class);
        questionRepository = mock(QuestionRepository.class);
        skillSubtopicRepository = mock(SkillSubtopicRepository.class);
        studyAnswerRepository = mock(StudyAnswerRepository.class);
        userSetUsageRepository = mock(UserSetUsageRepository.class);
        rotationService = mock(QuestionSetRotationService.class);
        questionBankService = mock(QuestionBankService.class);

        service = new StudySetCatalogServiceImpl(questionSetRepository, questionRepository,
                skillSubtopicRepository, studyAnswerRepository, userSetUsageRepository,
                rotationService, questionBankService);
    }

    @Test
    void listsSubtopicsOfTheNormalizedSkill() {
        // Arrange: skill nhập "Node JS" nhưng taxonomy lưu key đã chuẩn hoá "node.js"
        SkillSubtopic subtopic = subtopic(5L, "event loop", "Event loop", SubtopicSource.ADMIN);
        when(skillSubtopicRepository.findBySkillKeyAndStatusOrderBySortOrderAscIdAsc(
                SKILL_KEY, SubtopicStatus.ACTIVE)).thenReturn(List.of(subtopic));
        when(questionSetRepository.countBySubtopicId(5L)).thenReturn(2L);

        // Act
        List<StudySubtopicResponse> result = service.listSubtopics(SKILL);

        // Assert: khoá tra cứu là bản chuẩn hoá, số bộ đếm trên mọi độ khó
        assertThat(result).singleElement().satisfies(response -> {
            assertThat(response.getSubtopicKey()).isEqualTo("event loop");
            assertThat(response.getSource()).isEqualTo(SubtopicSource.ADMIN);
            assertThat(response.getSetCount()).isEqualTo(2L);
        });
    }

    @Test
    void returnsNoSubtopicWhenTheSkillIsBlank() {
        // Act + Assert: tên rỗng thì không có gì để chọn, cũng không chạm DB
        assertThat(service.listSubtopics("   ")).isEmpty();
        verifyNoInteractions(skillSubtopicRepository, questionSetRepository);
    }

    @Test
    void listsSetsInRotationOrderWithPerUserProgress() {
        // Arrange: rotation ưu tiên bộ 20 (chưa dùng); bộ 10 user đã làm 2/5 câu
        QuestionSet fresh = set(20L, "Fresh set");
        QuestionSet started = set(10L, "Started set");
        when(rotationService.prioritizedSetIds(SKILL_KEY, DifficultyLevel.BEGINNER,
                QuestionType.ESSAY, "en", USER_ID)).thenReturn(List.of(20L, 10L));
        when(questionSetRepository.findAllById(List.of(20L, 10L))).thenReturn(List.of(fresh, started));
        givenQuestions(20L, 4);
        givenQuestions(10L, 5);
        when(studyAnswerRepository.findAnsweredPoolQuestionIds(USER_ID))
                .thenReturn(List.of(poolId(10L, 0), poolId(10L, 1)));
        when(userSetUsageRepository.findByUserId(USER_ID)).thenReturn(List.of(usage(10L)));

        // Act
        List<StudyQuestionSetResponse> result = service.listSets(USER_ID, SKILL,
                DifficultyLevel.BEGINNER, QuestionType.ESSAY, "en");

        // Assert: giữ đúng thứ tự rotation, mỗi bộ mang trạng thái của riêng user
        assertThat(result).extracting(StudyQuestionSetResponse::getSetId).containsExactly(20L, 10L);

        StudyQuestionSetResponse first = result.get(0);
        assertThat(first.getStatus()).isEqualTo(StudySetStatus.NOT_STARTED);
        assertThat(first.getTotalQuestions()).isEqualTo(4);
        assertThat(first.getRemainingQuestions()).isEqualTo(4);
        assertThat(first.getAvailableAt()).isNull();

        StudyQuestionSetResponse second = result.get(1);
        assertThat(second.getStatus()).isEqualTo(StudySetStatus.IN_PROGRESS);
        assertThat(second.getAnsweredCount()).isEqualTo(2);
        assertThat(second.getRemainingQuestions()).isEqualTo(3);
        assertThat(second.getAvailableAt()).isNotNull();
    }

    @Test
    void marksASetCompletedWhenEveryQuestionWasAnswered() {
        // Arrange: bộ 10 có 3 câu và user đã trả lời cả 3
        when(rotationService.prioritizedSetIds(SKILL_KEY, DifficultyLevel.BEGINNER,
                QuestionType.ESSAY, "en", USER_ID)).thenReturn(List.of(10L));
        when(questionSetRepository.findAllById(List.of(10L))).thenReturn(List.of(set(10L, "Done set")));
        givenQuestions(10L, 3);
        when(studyAnswerRepository.findAnsweredPoolQuestionIds(USER_ID))
                .thenReturn(List.of(poolId(10L, 0), poolId(10L, 1), poolId(10L, 2)));
        when(userSetUsageRepository.findByUserId(USER_ID)).thenReturn(List.of());

        // Act
        List<StudyQuestionSetResponse> result = service.listSets(USER_ID, SKILL,
                DifficultyLevel.BEGINNER, QuestionType.ESSAY, "en");

        // Assert: bộ đã xong vẫn hiện (để user chọn học lại), nhưng remaining phải bằng 0
        assertThat(result).singleElement().satisfies(response -> {
            assertThat(response.getStatus()).isEqualTo(StudySetStatus.COMPLETED);
            assertThat(response.getRemainingQuestions()).isZero();
        });
    }

    @Test
    void returnsNoSetWhenTheCellIsStillEmpty() {
        // Arrange: cell chưa có bộ nào
        when(rotationService.prioritizedSetIds(SKILL_KEY, DifficultyLevel.ADVANCED,
                QuestionType.ESSAY, "en", USER_ID)).thenReturn(List.of());

        // Act + Assert: trả rỗng để FE mời user tạo bộ mới, không đọc thêm bảng nào
        assertThat(service.listSets(USER_ID, SKILL, DifficultyLevel.ADVANCED,
                QuestionType.ESSAY, "en")).isEmpty();
        verifyNoInteractions(questionRepository, questionSetRepository);
    }

    @Test
    void createsSetWithDefaultsAndNoProgress() {
        // Arrange: form chỉ gửi skill + độ khó, bỏ trống loại câu và số câu
        CreateQuestionSetRequest request = new CreateQuestionSetRequest();
        request.setSkillName("  AWS  ");
        request.setDifficulty(DifficultyLevel.INTERMEDIATE);
        QuestionSet created = set(40L, "AWS 3");
        when(questionBankService.createSetForUser(isNull(), eq("AWS"), eq(DifficultyLevel.INTERMEDIATE),
                eq(QuestionType.ESSAY), nullable(String.class), eq(10), isNull(), isNull(), eq(USER_ID)))
                .thenReturn(created);
        givenQuestions(40L, 6);

        // Act
        StudyQuestionSetResponse response = service.createSet(USER_ID, request);

        // Assert: mặc định ESSAY + 10 câu; số câu thật đọc lại từ DB, chưa ai trả lời
        verify(questionBankService).createSetForUser(isNull(), eq("AWS"), eq(DifficultyLevel.INTERMEDIATE),
                eq(QuestionType.ESSAY), nullable(String.class), eq(10), isNull(), isNull(), eq(USER_ID));
        assertThat(response.getSetId()).isEqualTo(40L);
        assertThat(response.getTotalQuestions()).isEqualTo(6);
        assertThat(response.getAnsweredCount()).isZero();
        assertThat(response.getStatus()).isEqualTo(StudySetStatus.NOT_STARTED);
    }

    @Test
    void passesTheRequestedSubtopicAndFocusToTheGenerator() {
        // Arrange: user chọn subtopic + tự nhập focus
        CreateQuestionSetRequest request = new CreateQuestionSetRequest();
        request.setSkillName(SKILL);
        request.setDifficulty(DifficultyLevel.BEGINNER);
        request.setQuestionType(QuestionType.ESSAY);
        request.setTargetSize(6);
        request.setSubtopicKey("event loop");
        request.setFocus("debug event loop leak");
        when(questionBankService.createSetForUser(any(), any(), any(), any(), any(), anyInt(),
                any(), any(), any())).thenReturn(set(41L, "Node 4"));

        // Act
        service.createSet(USER_ID, request);

        // Assert: subtopic/focus đi thẳng vào generator, không bị service ghi đè
        verify(questionBankService).createSetForUser(isNull(), eq(SKILL), eq(DifficultyLevel.BEGINNER),
                eq(QuestionType.ESSAY), nullable(String.class), eq(6), eq("event loop"),
                eq("debug event loop leak"), eq(USER_ID));
    }

    private void givenQuestions(Long setId, int count) {
        when(questionRepository.findBySetIdAndReviewStatusNotOrderByArchetypeAscIdAsc(
                setId, QuestionReviewStatus.REJECTED)).thenReturn(questions(setId, count));
    }

    private static QuestionSet set(Long id, String name) {
        QuestionSet set = QuestionSet.builder()
                .setName(name)
                .theme("theme " + id)
                .skillKey(SKILL_KEY)
                .difficulty(DifficultyLevel.BEGINNER)
                .questionType(QuestionType.ESSAY)
                .language("en")
                .build();
        set.setId(id);
        return set;
    }

    private static SkillSubtopic subtopic(Long id, String key, String name, SubtopicSource source) {
        SkillSubtopic subtopic = SkillSubtopic.builder()
                .skillKey(SKILL_KEY)
                .subtopicKey(key)
                .subtopicName(name)
                .source(source)
                .status(SubtopicStatus.ACTIVE)
                .sortOrder(0)
                .build();
        subtopic.setId(id);
        return subtopic;
    }

    private static UserSetUsage usage(Long setId) {
        return UserSetUsage.builder()
                .set(set(setId, "used set"))
                .useCount(1)
                .lastUsedAt(LocalDateTime.now().minusDays(2))
                .availableAt(LocalDateTime.now().plusDays(2))
                .build();
    }

    private static List<Question> questions(Long setId, int count) {
        List<Question> questions = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Question question = Question.builder()
                    .skillKey(SKILL_KEY)
                    .questionText("question " + setId + "-" + i)
                    .build();
            question.setId(poolId(setId, i));
            questions.add(question);
        }
        return questions;
    }

    /** Id câu gốc giả lập: setId * 100 + thứ tự, đủ xa nhau để hai bộ không trùng id. */
    private static Long poolId(Long setId, int index) {
        return setId * 100 + index;
    }
}