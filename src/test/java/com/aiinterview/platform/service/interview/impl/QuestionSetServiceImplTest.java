package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.model.dto.PendingSet;
import com.aiinterview.platform.model.dto.SetGeneration;
import com.aiinterview.platform.model.dto.SetGenerationContext;
import com.aiinterview.platform.model.entity.Question;
import com.aiinterview.platform.model.entity.QuestionSet;
import com.aiinterview.platform.model.entity.SkillSubtopic;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import com.aiinterview.platform.model.enums.QuestionSetScope;
import com.aiinterview.platform.model.enums.QuestionType;
import com.aiinterview.platform.model.enums.SubtopicSource;
import com.aiinterview.platform.model.enums.SubtopicStatus;
import com.aiinterview.platform.model.repository.QuestionSetRepository;
import com.aiinterview.platform.model.repository.SkillSubtopicRepository;
import com.aiinterview.platform.service.interview.AIQuestionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Dựng bộ từ kết quả AI: chọn subtopic đích, sinh set_name, chuẩn hoá archetype (spec 2026-11-24
 * §6, §7.3.1, §4.6). AI và repository đều là mock nên test chạy offline, không cần DB.
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class QuestionSetServiceImplTest {

    private QuestionSetServiceImpl service;
    private AIQuestionService aiQuestionService;
    private QuestionSetRepository questionSetRepository;
    private SkillSubtopicRepository skillSubtopicRepository;

    @BeforeEach
    void setUp() {
        aiQuestionService = mock(AIQuestionService.class);
        questionSetRepository = mock(QuestionSetRepository.class);
        skillSubtopicRepository = mock(SkillSubtopicRepository.class);
        service = new QuestionSetServiceImpl(aiQuestionService, questionSetRepository,
                skillSubtopicRepository, new ObjectMapper());
        // sets-per-subtopic đọc từ @Value nên phải tiêm tay
        ReflectionTestUtils.setField(service, "setsPerSubtopic", 1);

        // Mặc định: skill chưa có subtopic admin, cell chưa có bộ nào
        when(skillSubtopicRepository.findBySkillKeyAndStatusOrderBySortOrderAscIdAsc(anyString(), any()))
                .thenReturn(List.of());
        when(questionSetRepository.countBySkillKeyAndDifficultyAndQuestionTypeAndLanguage(
                anyString(), any(), any(), anyString())).thenReturn(0L);
        when(questionSetRepository.findBySetName(anyString())).thenReturn(Optional.empty());
    }

    private SetGenerationContext context(int targetSize) {
        return new SetGenerationContext("docker", "Docker", DifficultyLevel.BEGINNER, QuestionType.ESSAY,
                "en", QuestionSetScope.STUDY, targetSize, List.of(), List.of(), List.of(), List.of(),
                Map.of(QuestionArchetype.DEFINITION, 2, QuestionArchetype.SCENARIO, 2));
    }

    /** Ngữ cảnh của form "user tự tạo bộ": user chọn sẵn subtopic và chủ đề. */
    private SetGenerationContext requestedContext(String subtopicKey, String focus) {
        return new SetGenerationContext("docker", "Docker", DifficultyLevel.BEGINNER, QuestionType.ESSAY,
                "en", QuestionSetScope.STUDY, 10, List.of(), List.of(), List.of(), List.of(),
                Map.of(), subtopicKey, focus);
    }

    private SetGeneration.GeneratedQuestion question(String text, String archetype) {
        return new SetGeneration.GeneratedQuestion(text, "answer", "because", null, archetype, "BEGINNER");
    }

    @Test
    void keepsTheSetWhenArchetypeCountsMissTheQuota() {
        // Arrange: quota xin 2 DEFINITION + 2 SCENARIO, AI chỉ trả 2 câu và cả hai đều SCENARIO
        when(aiQuestionService.generateSet(any())).thenReturn(new SetGeneration("local dev setup", "volumes",
                List.of(question("How do you mount a named volume?", "SCENARIO"),
                        question("What happens when a volume is removed?", "SCENARIO"))));

        // Act
        PendingSet result = service.generate(context(10));

        // Assert: lệch quota chỉ log WARN, vẫn lưu — chặn ở đây biến một lần AI lệch thành lỗi 500
        assertThat(result.questions()).hasSize(2);
        assertThat(result.set().getTheme()).isEqualTo("local dev setup");
    }

    @Test
    void fallsBackToDefinitionWhenAiReturnsAnUnknownArchetype() {
        // Arrange: AI trả nhãn archetype lạ
        when(aiQuestionService.generateSet(any())).thenReturn(new SetGeneration("local dev setup", "volumes",
                List.of(question("What is a bind mount?", "MYSTERY"))));

        // Act
        PendingSet result = service.generate(context(10));

        // Assert: hạ về DEFINITION thay vì làm hỏng cả bộ
        assertThat(result.questions()).extracting(Question::getArchetype)
                .containsExactly(QuestionArchetype.DEFINITION);
    }

    @Test
    void retriesWithTheNextSequenceWhenSetNameIsTaken() {
        // Arrange: cell đã có 1 bộ nên tên ứng viên là "Basic Docker 2", nhưng tên đó vừa bị chiếm
        when(questionSetRepository.countBySkillKeyAndDifficultyAndQuestionTypeAndLanguage(
                anyString(), any(), any(), anyString())).thenReturn(1L);
        when(questionSetRepository.findBySetName("Basic Docker 2"))
                .thenReturn(Optional.of(QuestionSet.builder().setName("Basic Docker 2").build()));
        when(aiQuestionService.generateSet(any())).thenReturn(new SetGeneration("local dev setup", "volumes",
                List.of(question("What is a bind mount?", "DEFINITION"))));

        // Act
        PendingSet result = service.generate(context(10));

        // Assert: nhảy sang n+1 đúng một lần, không vòng lặp vô hạn
        assertThat(result.set().getSetName()).isEqualTo("Basic Docker 3");
    }

    @Test
    void reusesAdminSubtopicInsteadOfCreatingANewLabel() {
        // Arrange: skill đã có taxonomy admin và AI chọn đúng một key trong đó
        SkillSubtopic admin = SkillSubtopic.builder()
                .id(7L).skillKey("docker").subtopicKey("networking").subtopicName("Docker networking")
                .source(SubtopicSource.ADMIN).status(SubtopicStatus.ACTIVE).sortOrder(0).build();
        when(skillSubtopicRepository.findBySkillKeyAndStatusOrderBySortOrderAscIdAsc(anyString(), any()))
                .thenReturn(List.of(admin));
        when(questionSetRepository.countBySubtopicIdAndDifficulty(7L, DifficultyLevel.BEGINNER)).thenReturn(0L);
        when(aiQuestionService.generateSet(any())).thenReturn(new SetGeneration("container network setup", "networking",
                List.of(question("What is a bridge network?", "DEFINITION"))));

        // Act
        PendingSet result = service.generate(context(10));

        // Assert: dùng lại row admin, không tạo nhãn mới, và AI bị ràng buộc vào danh sách
        assertThat(result.set().getSubtopic()).isSameAs(admin);
        verify(skillSubtopicRepository, never()).save(any(SkillSubtopic.class));

        ArgumentCaptor<SetGenerationContext> captor = ArgumentCaptor.forClass(SetGenerationContext.class);
        verify(aiQuestionService).generateSet(captor.capture());
        assertThat(captor.getValue().constraintConcepts()).containsExactly("networking");
    }

    @Test
    void suggestsNewSubtopicWhenSkillHasNoAdminTaxonomy() {
        // Arrange: skill chưa có subtopic admin nên AI tự đặt nhãn
        when(aiQuestionService.generateSet(any())).thenReturn(new SetGeneration("local dev setup", "Container Networking",
                List.of(question("What is a bridge network?", "DEFINITION"))));

        // Act
        PendingSet result = service.generate(context(10));

        // Assert: nhãn được normalize và để id null — caller phải persist subtopic trước set
        SkillSubtopic subtopic = result.set().getSubtopic();
        assertThat(subtopic.getSubtopicKey()).isEqualTo("container networking");
        assertThat(subtopic.getSource()).isEqualTo(SubtopicSource.AI_SUGGESTED);
        assertThat(subtopic.getId()).isNull();
    }

    @Test
    void dropsDuplicatedQuestionsInsideTheSameSet() {
        // Arrange: hai câu chỉ khác dấu câu nên ra cùng content_key
        when(aiQuestionService.generateSet(any())).thenReturn(new SetGeneration("local dev setup", "volumes",
                List.of(question("What is a bind mount?", "DEFINITION"),
                        question("what is a bind mount", "DEFINITION"))));

        // Act
        PendingSet result = service.generate(context(10));

        // Assert: unique (skill_key, content_key) sẽ làm cả lô insert fail, nên bỏ câu trùng tại đây
        assertThat(result.questions()).hasSize(1);
    }

    @Test
    void usesTheSubtopicPickedByTheUser() {
        // Arrange: user chọn subtopic "volumes", skill chưa có taxonomy admin
        SkillSubtopic volumes = SkillSubtopic.builder()
                .id(9L).skillKey("docker").subtopicKey("volumes").subtopicName("Docker volumes")
                .source(SubtopicSource.AI_SUGGESTED).status(SubtopicStatus.ACTIVE).sortOrder(0).build();
        when(skillSubtopicRepository.findBySkillKeyAndSubtopicKey("docker", "volumes"))
                .thenReturn(Optional.of(volumes));
        when(questionSetRepository.countBySubtopicIdAndDifficulty(9L, DifficultyLevel.BEGINNER)).thenReturn(0L);
        when(aiQuestionService.generateSet(any())).thenReturn(new SetGeneration("local dev setup", "AI label",
                List.of(question("How do you mount a named volume?", "DEFINITION"))));

        // Act
        PendingSet result = service.generate(requestedContext("volumes", "debug volume mount"));

        // Assert: gắn đúng subtopic user chọn, AI bị khoá vào đúng nhãn đó chứ không đổi nhãn
        assertThat(result.set().getSubtopic()).isSameAs(volumes);
        ArgumentCaptor<SetGenerationContext> captor = ArgumentCaptor.forClass(SetGenerationContext.class);
        verify(aiQuestionService).generateSet(captor.capture());
        assertThat(captor.getValue().constraintConcepts()).containsExactly("volumes");
        assertThat(captor.getValue().requestedTheme()).isEqualTo("debug volume mount");
    }

    @Test
    void rejectsThePickedSubtopicWhenItAlreadyHasASetForThisDifficulty() {
        // Arrange: subtopic "volumes" đã có 1 bộ BEGINNER, quota sets-per-subtopic = 1
        SkillSubtopic volumes = SkillSubtopic.builder()
                .id(9L).skillKey("docker").subtopicKey("volumes").subtopicName("Docker volumes")
                .source(SubtopicSource.ADMIN).status(SubtopicStatus.ACTIVE).sortOrder(0).build();
        when(skillSubtopicRepository.findBySkillKeyAndSubtopicKey("docker", "volumes"))
                .thenReturn(Optional.of(volumes));
        when(questionSetRepository.countBySubtopicIdAndDifficulty(9L, DifficultyLevel.BEGINNER)).thenReturn(1L);

        // Act + Assert: báo lỗi rõ ràng thay vì sinh thêm bộ trùng subtopic
        assertThatThrownBy(() -> service.generate(requestedContext("volumes", null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("volumes");
        verify(aiQuestionService, never()).generateSet(any());
    }
}
