package com.aiinterview.platform.rubric;

import com.aiinterview.platform.common.exception.*;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import static com.aiinterview.platform.rubric.RubricDefinition.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RubricServiceTest {
    RubricRevisionRepository repository = mock(RubricRevisionRepository.class);
    RubricService service = new RubricService(repository, new ObjectMapper().findAndRegisterModules());
    static Criterion criterion(String id, int weight) {
        return new Criterion(id, id, "Evidence", BigDecimal.valueOf(weight), List.of("Absent", "Weak", "Partial", "Good", "Excellent"));
    }
    static Update request(long revision) {
        return new Update(revision, "Definition", List.of(criterion("accuracy", 60), criterion("example", 40)),
                List.of(new Classification("Needs work", BigDecimal.ZERO), new Classification("Good", new BigDecimal("7"))));
    }
    RubricDefinition definition() {
        Update r = request(0);
        return new RubricDefinition(QuestionArchetype.DEFINITION, 1, r.title(), r.criteria(), r.classifications(), Instant.now());
    }
    @Test void weightedCalculationAndHalfUpClassification() {
        Result r = service.calculate(definition(), Map.of("accuracy", 3.3, "example", 2.0));
        assertThat(r.score()).isEqualByComparingTo("7.0");
        assertThat(r.classification()).isEqualTo("Good");
        assertThat(r.contributions().get("accuracy")).isEqualByComparingTo("4.95");
        assertThat(service.calculate(definition(), Map.of("accuracy", 0.0, "example", 0.0)).score()).isEqualByComparingTo("0.0");
        assertThat(service.calculate(definition(), Map.of("accuracy", 4.0, "example", 4.0)).score()).isEqualByComparingTo("10.0");
    }
    @Test void rejectsInvalidAiScoresAndIds() {
        for (double invalid : new double[]{-0.01, 4.01, Double.NaN, Double.POSITIVE_INFINITY})
            assertThatThrownBy(() -> service.calculate(definition(), Map.of("accuracy", invalid, "example", 2.0))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.calculate(definition(), Map.of("wrong", 2.0, "example", 2.0))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.calculate(definition(), Map.of("accuracy", 2.0))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.calculate(definition(), Map.of("accuracy", 2.0, "example", 2.0, "extra", 1.0))).isInstanceOf(BadRequestException.class);
    }
    @Test void validatesWeightsDescriptorsAndDuplicateIds() {
        Update r = request(0);
        for (List<Criterion> criteria : List.of(List.of(criterion("a", 99)), List.of(criterion("a", 0), criterion("b", 100)),
                List.of(criterion("a", 50), criterion("a", 50)),
                List.of(new Criterion("a", "A", "D", new BigDecimal("100"), List.of("one"))), List.of(new Criterion("a", "A", "D", new BigDecimal("100"), Arrays.asList("a", "b", null, "d", "e"))))) {
            assertThatThrownBy(() -> service.validate(new Update(0L, "T", criteria, r.classifications()))).isInstanceOf(BadRequestException.class);
        }
    }
    @Test void thresholdsMustStartAtZeroStrictlyAscendAndStayWithinTen() {
        for (List<Classification> classes : List.of(
                List.of(new Classification("A", BigDecimal.ONE)),
                List.of(new Classification("A", BigDecimal.ZERO), new Classification("B", BigDecimal.ZERO)),
                List.of(new Classification("A", BigDecimal.ZERO), new Classification("B", new BigDecimal("11"))),
                List.of(new Classification("A", BigDecimal.ZERO), new Classification("B", new BigDecimal("5")), new Classification("C", BigDecimal.ONE))))
            assertThatThrownBy(() -> service.validate(new Update(0L, "T", request(0).criteria(), classes))).isInstanceOf(BadRequestException.class);
    }
    @Test void missingConfigurationIsExplicitAndStaleUpdatesNeverWrite() {
        when(repository.findFirstByArchetypeOrderByRevisionDesc("DEFINITION")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.latest(QuestionArchetype.DEFINITION)).isInstanceOf(ResourceNotFoundException.class).hasMessageContaining("not configured");
        assertThatThrownBy(() -> service.update(QuestionArchetype.DEFINITION, request(1))).isInstanceOf(ConflictException.class);
        verify(repository, never()).saveAndFlush(any());
    }
    @Test void snapshotRoundTripsAndDefinitionIsImmutable() throws Exception {
        RubricDefinition d = definition();
        RubricDefinition copy = new ObjectMapper().findAndRegisterModules().readValue(service.snapshot(d), RubricDefinition.class);
        assertThat(copy).isEqualTo(d);
        assertThatThrownBy(() -> copy.criteria().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copy.criteria().get(0).descriptors().clear()).isInstanceOf(UnsupportedOperationException.class);
    }
    @Test void databaseCollisionBecomesConflict() {
        when(repository.findFirstByArchetypeOrderByRevisionDesc(anyString())).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any())).thenThrow(new org.springframework.dao.DataIntegrityViolationException("duplicate"));
        assertThatThrownBy(() -> service.update(QuestionArchetype.DEFINITION, request(0))).isInstanceOf(ConflictException.class);
    }
    @Test void httpNullDescriptorReturns400AndListUsesEnvelope() throws Exception {
        when(repository.findFirstByArchetypeOrderByRevisionDesc(anyString())).thenReturn(Optional.empty());
        var mapper = new ObjectMapper().findAndRegisterModules();
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders
                .standaloneSetup(new AdminRubricController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        var invalid = new Update(0L, "Title", List.of(new Criterion("a", "A", "Description", new BigDecimal("100"), Arrays.asList("a", "b", null, "d", "e"))), request(0).classifications());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/admin/rubrics/DEFINITION")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(invalid)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/admin/rubrics"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.success").value(true))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data").isArray());
    }
    @Test void nullInitializeAndPreviewBodiesReturn400() throws Exception {
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders
                .standaloneSetup(new AdminRubricController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/admin/rubrics/DEFINITION/initialize")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("null"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/admin/rubrics/DEFINITION/preview")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("null"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
    }
}
