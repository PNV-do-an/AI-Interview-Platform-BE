package com.aiinterview.platform.service.admin.impl;

import com.aiinterview.platform.common.exception.ConflictException;
import com.aiinterview.platform.config.StudyQuestionSetProperties;
import com.aiinterview.platform.model.dto.request.AdminQuestionCreateRequest;
import com.aiinterview.platform.model.dto.request.SubtopicUpdateRequest;
import com.aiinterview.platform.model.dto.response.AdminQuestionResponse;
import com.aiinterview.platform.model.dto.response.SkillSubtopicResponse;
import com.aiinterview.platform.model.dto.response.SubtopicCoverageResponse;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.entity.QuestionSet;
import com.aiinterview.platform.model.entity.SkillSubtopic;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import com.aiinterview.platform.model.enums.QuestionReviewStatus;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.model.enums.SubtopicSource;
import com.aiinterview.platform.model.enums.SubtopicStatus;
import com.aiinterview.platform.model.repository.QuestionRepository;
import com.aiinterview.platform.model.repository.QuestionSetRepository;
import com.aiinterview.platform.model.repository.SkillSubtopicRepository;
import com.aiinterview.platform.model.repository.UserRepository;
import com.aiinterview.platform.model.repository.UserSetUsageRepository;
import com.aiinterview.platform.service.interview.QuestionSetService;
import com.aiinterview.platform.service.infra.OpenAiClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Hậu kiểm câu hỏi phía admin (spec 2026-11-24 §7.4, §7.7, §7.9): chặn câu trùng cell,
 * gộp subtopic và đọc coverage.
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>; test ngoại lệ
 * gộp Act + Assert một khối theo convention của repo.</p>
 */
class QuestionSetAdminServiceTest {

    private static final long SET_ID = 5L;
    private static final long SOURCE_SUBTOPIC_ID = 31L;
    private static final long TARGET_SUBTOPIC_ID = 32L;
    private static final String SKILL_KEY = "docker";

    private QuestionRepository questionRepository;
    private QuestionSetRepository questionSetRepository;
    private SkillSubtopicRepository skillSubtopicRepository;
    private QuestionSetAdminServiceImpl service;

    @BeforeEach
    void setUp() {
        questionRepository = mock(QuestionRepository.class);
        questionSetRepository = mock(QuestionSetRepository.class);
        skillSubtopicRepository = mock(SkillSubtopicRepository.class);
        service = new QuestionSetAdminServiceImpl(questionRepository, questionSetRepository, skillSubtopicRepository,
                mock(QuestionSetService.class), new StudyQuestionSetProperties(), mock(UserRepository.class),
                mock(UserSetUsageRepository.class), new ObjectMapper(), transactionTemplate(), mock(OpenAiClient.class));
    }

    @Test
    void rejectsAQuestionWhoseContentKeyAlreadyExistsInTheCell() {
        // Arrange: câu cùng nghĩa đã nằm trong cell của skill
        when(questionSetRepository.findById(SET_ID)).thenReturn(Optional.of(questionSet(SET_ID)));
        when(questionRepository.existsBySkillKeyAndContentKey(eq(SKILL_KEY), anyString())).thenReturn(true);

        // Act + Assert
        assertThatThrownBy(() -> service.addQuestion(SET_ID, request("Khi nào dùng Docker volume?")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining(SKILL_KEY);
        verify(questionRepository, never()).save(any(Question.class));
    }

    @Test
    void storesAnAdminQuestionAsApprovedAndOwningTheSet() {
        // Arrange: câu mới hoàn toàn
        when(questionSetRepository.findById(SET_ID)).thenReturn(Optional.of(questionSet(SET_ID)));
        when(questionRepository.existsBySkillKeyAndContentKey(eq(SKILL_KEY), anyString())).thenReturn(false);
        when(questionRepository.save(any(Question.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        AdminQuestionResponse response = service.addQuestion(SET_ID, request("Khi nào dùng Docker volume?"));

        // Assert: admin tạo thì duyệt luôn, gắn đúng bộ, vẫn có content_key + fingerprint chống trùng
        assertThat(response.getReviewStatus()).isEqualTo(QuestionReviewStatus.APPROVED);
        assertThat(response.getSource()).isEqualTo("ADMIN");
        assertThat(response.getAiGenerated()).isFalse();

        Question saved = captureSavedQuestion();
        assertThat(saved.getContentKey()).isNotBlank();
        assertThat(saved.getFingerprint()).isNotBlank();
        assertThat(saved.getSet().getId()).isEqualTo(SET_ID);
        assertThat(saved.getArchetype()).isEqualTo(QuestionArchetype.DEFINITION);
        assertThat(saved.getSkillKey()).isEqualTo(SKILL_KEY);
    }

    @Test
    void mergingSubtopicRepointsSetsAndMarksTheSourceMerged() {
        // Arrange: 2 bộ đang trỏ vào nhãn AI
        SkillSubtopic source = subtopic(SOURCE_SUBTOPIC_ID, "ci pipeline", SubtopicSource.AI_SUGGESTED);
        SkillSubtopic target = subtopic(TARGET_SUBTOPIC_ID, "networking", SubtopicSource.ADMIN);
        when(skillSubtopicRepository.findById(SOURCE_SUBTOPIC_ID)).thenReturn(Optional.of(source));
        when(skillSubtopicRepository.findById(TARGET_SUBTOPIC_ID)).thenReturn(Optional.of(target));
        QuestionSet first = questionSet(5L);
        QuestionSet second = questionSet(6L);
        first.setSubtopic(source);
        second.setSubtopic(source);
        when(questionSetRepository.findBySubtopicId(SOURCE_SUBTOPIC_ID)).thenReturn(List.of(first, second));
        when(skillSubtopicRepository.save(any(SkillSubtopic.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        SkillSubtopicResponse response = service.mergeSubtopic(SOURCE_SUBTOPIC_ID, TARGET_SUBTOPIC_ID);

        // Assert: bộ được repoint sang đích, row nguồn chỉ đổi trạng thái (giữ để truy vết)
        assertThat(response.getSubtopicKey()).isEqualTo("networking");
        assertThat(source.getStatus()).isEqualTo(SubtopicStatus.MERGED);
        assertThat(first.getSubtopic()).isSameAs(target);
        assertThat(second.getSubtopic()).isSameAs(target);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<QuestionSet>> repointed = ArgumentCaptor.forClass(List.class);
        verify(questionSetRepository).saveAll(repointed.capture());
        assertThat(repointed.getValue()).hasSize(2);
    }

    @Test
    void coverageFlagsAiSuggestedLabelsAndMissingSubtopic() {
        // Arrange: một nhãn AI đã có bộ, một nhãn ADMIN chưa có bộ nào
        SkillSubtopic aiSuggested = subtopic(SOURCE_SUBTOPIC_ID, "ci pipeline", SubtopicSource.AI_SUGGESTED);
        SkillSubtopic missing = subtopic(TARGET_SUBTOPIC_ID, "volumes", SubtopicSource.ADMIN);
        when(skillSubtopicRepository.findBySkillKeyOrderBySortOrderAscIdAsc(SKILL_KEY))
                .thenReturn(List.of(aiSuggested, missing));
        when(questionSetRepository.countBySubtopicId(SOURCE_SUBTOPIC_ID)).thenReturn(1L);
        when(questionRepository.countBySetSubtopicId(SOURCE_SUBTOPIC_ID)).thenReturn(10L);

        // Act
        SubtopicCoverageResponse coverage = service.getCoverage(SKILL_KEY);

        // Assert
        assertThat(coverage.getSkillKey()).isEqualTo(SKILL_KEY);
        assertThat(coverage.getSubtopics()).hasSize(2);
        assertThat(coverage.getSubtopics().get(0).getState()).isEqualTo("REVIEW");
        assertThat(coverage.getSubtopics().get(0).getQuestionCount()).isEqualTo(10);
        assertThat(coverage.getSubtopics().get(1).getState()).isEqualTo("MISSING");
        assertThat(coverage.getSubtopics().get(1).getSetCount()).isZero();
    }

    @Test
    void savingSubtopicsUpsertsByNormalizedKeyAsAdminSource() {
        // Arrange: nhãn đã tồn tại do AI đặt, admin khai báo lại với tên khác
        SkillSubtopic existing = subtopic(SOURCE_SUBTOPIC_ID, "networking", SubtopicSource.AI_SUGGESTED);
        existing.setSubtopicName("nhãn AI");
        when(skillSubtopicRepository.findBySkillKeyAndSubtopicKey(SKILL_KEY, "networking"))
                .thenReturn(Optional.of(existing));
        when(skillSubtopicRepository.findBySkillKeyAndSubtopicKey(SKILL_KEY, "volumes"))
                .thenReturn(Optional.empty());
        when(skillSubtopicRepository.save(any(SkillSubtopic.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(skillSubtopicRepository.findBySkillKeyOrderBySortOrderAscIdAsc(SKILL_KEY))
                .thenReturn(List.of(existing));

        // Act
        List<SkillSubtopicResponse> responses = service.saveSubtopics(SKILL_KEY,
                List.of(item("Networking", "Docker networking"), item("volumes", "Docker volumes")));

        // Assert: row cũ được nâng thành ADMIN (không tạo trùng), key mới tạo thêm
        assertThat(existing.getSource()).isEqualTo(SubtopicSource.ADMIN);
        assertThat(existing.getSubtopicName()).isEqualTo("Docker networking");
        assertThat(responses).hasSize(1);
        verify(skillSubtopicRepository, times(2)).save(any(SkillSubtopic.class));
    }

    private AdminQuestionCreateRequest request(String questionText) {
        AdminQuestionCreateRequest request = new AdminQuestionCreateRequest();
        request.setQuestionText(questionText);
        request.setCorrectAnswer("B");
        request.setExplanation("Giải thích");
        return request;
    }

    private SubtopicUpdateRequest.Item item(String key, String name) {
        SubtopicUpdateRequest.Item item = new SubtopicUpdateRequest.Item();
        item.setKey(key);
        item.setName(name);
        return item;
    }

    private QuestionSet questionSet(Long id) {
        QuestionSet set = QuestionSet.builder()
                .setName("Basic Docker " + id)
                .skillKey(SKILL_KEY)
                .skillName("Docker")
                .difficulty(DifficultyLevel.BEGINNER)
                .questionType(QuestionType.ESSAY)
                .language("en")
                .theme("docker cơ bản")
                .archetypeQuota("{}")
                .build();
        set.setId(id);
        return set;
    }

    private SkillSubtopic subtopic(Long id, String subtopicKey, SubtopicSource source) {
        SkillSubtopic subtopic = SkillSubtopic.builder()
                .skillKey(SKILL_KEY)
                .subtopicKey(subtopicKey)
                .subtopicName(subtopicKey)
                .source(source)
                .status(SubtopicStatus.ACTIVE)
                .sortOrder(0)
                .build();
        subtopic.setId(id);
        return subtopic;
    }

    private Question captureSavedQuestion() {
        ArgumentCaptor<Question> captor = ArgumentCaptor.forClass(Question.class);
        verify(questionRepository).save(captor.capture());
        return captor.getValue();
    }

    /** TX thật nhưng transaction manager là mock: callback chạy ngay, commit/rollback không đụng DB. */
    private TransactionTemplate transactionTemplate() {
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus(true));
        return new TransactionTemplate(transactionManager);
    }
}
