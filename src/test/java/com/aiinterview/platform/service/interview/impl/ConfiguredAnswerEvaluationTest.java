package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.common.exception.AiInvalidOutputException;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import com.aiinterview.platform.rubric.*;
import com.aiinterview.platform.service.ai.credit.AiExecutionTemplate;
import com.aiinterview.platform.service.infra.OpenAiClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

class ConfiguredAnswerEvaluationTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final RubricService rubricService = new RubricService(mock(RubricRevisionRepository.class), mapper);
    private final AIQuestionServiceImpl service = new AIQuestionServiceImpl(
            mock(AiExecutionTemplate.class), mock(OpenAiClient.class), mapper, rubricService);
    private RubricDefinition definition() {
        var descriptors = List.of("Missing", "Weak", "Partial", "Good", "Excellent");
        return new RubricDefinition(QuestionArchetype.DEBUGGING, 7L, "Debugging",
                List.of(new RubricDefinition.Criterion("diagnosis", "Diagnosis", "Find cause", new BigDecimal("60"), descriptors),
                        new RubricDefinition.Criterion("verification", "Verification", "Verify fix", new BigDecimal("40"), descriptors)),
                List.of(new RubricDefinition.Classification("Developing", BigDecimal.ZERO),
                        new RubricDefinition.Classification("Good", new BigDecimal("6"))), Instant.EPOCH);
    }
    @Test void computesWeightedTotalAndCapturesRevisionIgnoringAiSelfReportedScore() throws Exception {
        var result = service.mapConfiguredEvaluation(mapper.readTree("""
                {"criteria":[{"name":"diagnosis","score":3,"comment":"cause found"},
                {"name":"verification","score":2,"comment":"missing regression"}],"score":10,"is_correct":false,
                "feedback":"Verify the fix","model_answer":"Reference"}
                """), definition(), "immutable snapshot", "fallback", null);
        assertThat(result.getScore()).isEqualTo(6.5);
        assertThat(result.getClassification()).isEqualTo("Good");
        assertThat(result.getRubricRevision()).isEqualTo(7L);
        assertThat(result.getRubricSnapshot()).isEqualTo("immutable snapshot");
        assertThat(result.getCriteria().get(0).getContribution()).isEqualTo(4.5);
        assertThat(result.getCriteria().get(1).getWeight()).isEqualTo(40.0);
    }
    @Test void rejectsMissingDuplicateExtraAndOutOfRangeCriteria() {
        for (String json : List.of(
                "{\"criteria\":[{\"name\":\"diagnosis\",\"score\":3}]}",
                "{\"criteria\":[{\"name\":\"diagnosis\",\"score\":3},{\"name\":\"diagnosis\",\"score\":2}]}",
                "{\"criteria\":[{\"name\":\"diagnosis\",\"score\":3},{\"name\":\"other\",\"score\":2}]}",
                "{\"criteria\":[{\"name\":\"diagnosis\",\"score\":5},{\"name\":\"verification\",\"score\":2}]}")) {
            assertThatThrownBy(() -> service.mapConfiguredEvaluation(mapper.readTree(json), definition(), "snapshot", "", ""))
                    .isInstanceOf(AiInvalidOutputException.class);
        }
    }
    @Test void rejectsUnknownClassifierOutputInsteadOfSilentlyDefaulting() throws Exception {
        assertThat(service.parseArchetype(mapper.readTree("{\"archetype\":\"TRADE_OFF\"}")))
                .isEqualTo(QuestionArchetype.TRADE_OFF);
        assertThatThrownBy(() -> service.parseArchetype(mapper.readTree("{\"archetype\":\"OTHER\"}")))
                .isInstanceOf(AiInvalidOutputException.class);
    }
}
