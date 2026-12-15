package com.aiinterview.platform.service.ai;

import com.aiinterview.platform.model.dto.response.AnswerEvaluationResponse;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import com.aiinterview.platform.model.repository.InterviewAnswerRepository;
import com.aiinterview.platform.model.repository.InterviewReportRepository;
import com.aiinterview.platform.model.repository.InterviewSessionRepository;
import com.aiinterview.platform.service.interview.AIQuestionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AvatarArchetypeEvaluationServiceTest {

    private AIQuestionService ai;
    private AvatarArchetypeEvaluationService service;

    @BeforeEach
    void setUp() {
        ai = mock(AIQuestionService.class);
        service = new AvatarArchetypeEvaluationService(
                mock(InterviewSessionRepository.class),
                mock(InterviewAnswerRepository.class),
                mock(InterviewReportRepository.class),
                ai,
                new ObjectMapper(),
                mock(PlatformTransactionManager.class),
                mock(EntityManager.class));
    }

    @Test
    void scoresConfirmedAnswerUsingItsArchetypeRubric() {
        var snapshot = new AvatarArchetypeEvaluationService.Snapshot(false,
                List.of(new AvatarArchetypeEvaluationService.Seed(
                        "Explain Docker images", QuestionArchetype.DEFINITION, 7L)),
                List.of(new AvatarArchetypeEvaluationService.Turn(
                        19L, 0, "Explain Docker images", "An image packages an application.",
                        LocalDateTime.now(), 12, null)));
        when(ai.evaluateAnswer(eq(QuestionArchetype.DEFINITION), eq("Explain Docker images"),
                isNull(), isNull(), eq("An image packages an application.")))
                .thenReturn(evaluation());

        AvatarArchetypeEvaluationService.TurnEvaluation result = service.evaluate(snapshot).get(0);

        assertThat(result.status()).isEqualTo("SCORED");
        assertThat(result.sourceQuestionId()).isEqualTo(7L);
        assertThat(result.evaluation().getScore()).isEqualTo(8.0);
    }

    @Test
    void marksAnswerUnscoredWhenProviderFails() {
        var snapshot = new AvatarArchetypeEvaluationService.Snapshot(false,
                List.of(new AvatarArchetypeEvaluationService.Seed(
                        "Explain Docker images", QuestionArchetype.DEFINITION, 7L)),
                List.of(new AvatarArchetypeEvaluationService.Turn(
                        19L, 0, "Explain Docker images", "An image packages an application.",
                        LocalDateTime.now(), 12, null)));
        when(ai.evaluateAnswer(eq(QuestionArchetype.DEFINITION), anyString(), isNull(), isNull(), anyString()))
                .thenThrow(new IllegalStateException("provider unavailable"));

        AvatarArchetypeEvaluationService.TurnEvaluation result = service.evaluate(snapshot).get(0);

        assertThat(result.status()).isEqualTo("EVALUATION_FAILED");
        assertThat(result.evaluation()).isNull();
    }

    private AnswerEvaluationResponse evaluation() {
        return AnswerEvaluationResponse.builder()
                .rubricArchetype(QuestionArchetype.DEFINITION.name())
                .rubricRevision(3L)
                .rubricSnapshot("{\"version\":1}")
                .score(8.0)
                .feedback("Answer correctly explains the image.")
                .criteria(List.of(AnswerEvaluationResponse.Criterion.builder()
                        .criterionId("concept_accuracy")
                        .score(4.0)
                        .build()))
                .build();
    }
}
