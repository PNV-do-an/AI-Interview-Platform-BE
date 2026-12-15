package com.aiinterview.platform.rubric;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ConflictException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;
import static com.aiinterview.platform.rubric.RubricDefinition.*;

@Service
@Transactional(readOnly = true)
public class RubricService {
    private final RubricRevisionRepository repository;
    private final ObjectMapper mapper;
    public RubricService(RubricRevisionRepository repository, ObjectMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }
    public RubricDefinition latest(QuestionArchetype archetype) {
        return repository.findFirstByArchetypeOrderByRevisionDesc(archetype.name())
                .map(this::read).orElseThrow(() -> new ResourceNotFoundException("Rubric is not configured for " + archetype));
    }
    public List<RubricDefinition> list() {
        return Arrays.stream(QuestionArchetype.values())
                .map(a -> repository.findFirstByArchetypeOrderByRevisionDesc(a.name()))
                .flatMap(Optional::stream).map(this::read).toList();
    }
    public String snapshot(RubricDefinition definition) {
        try { return mapper.writeValueAsString(definition); }
        catch (JsonProcessingException e) { throw new IllegalStateException("Cannot serialize rubric snapshot", e); }
    }
    private RubricDefinition read(RubricRevision row) {
        try { return mapper.readValue(row.getSnapshot(), RubricDefinition.class); }
        catch (JsonProcessingException e) { throw new IllegalStateException("Cannot read persisted rubric snapshot", e); }
    }
    @Transactional
    public RubricDefinition update(QuestionArchetype archetype, Update request) {
        validate(request);
        long current = repository.findFirstByArchetypeOrderByRevisionDesc(archetype.name()).map(this::read)
                .map(RubricDefinition::revision).orElse(0L);
        if (request.expectedRevision() != current) throw new ConflictException("Stale rubric revision; reload before saving");
        RubricDefinition next = new RubricDefinition(archetype, Math.addExact(current, 1), request.title(),
                request.criteria(), request.classifications(), Instant.now());
        try { repository.saveAndFlush(new RubricRevision(next, snapshot(next))); }
        catch (DataIntegrityViolationException e) { throw new ConflictException("Concurrent rubric update; reload before saving"); }
        return next;
    }
    private static boolean blank(String value) { return value == null || value.isBlank(); }
    private static void require(boolean condition, String message) {
        if (!condition) throw new BadRequestException(message);
    }
    public void validate(Update request) {
        require(request != null, "Rubric body is required");
        require(request.expectedRevision() != null && request.expectedRevision() >= 0, "expectedRevision must be nonnegative");
        require(!blank(request.title()) && request.title().length() <= 200, "Title is required (maximum 200 characters)");
        require(request.criteria() != null && !request.criteria().isEmpty() && request.criteria().size() <= 50, "Provide 1..50 criteria");
        Set<String> ids = new HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        for (Criterion c : request.criteria()) {
            require(c != null && !blank(c.id()) && c.id().matches("[a-zA-Z0-9_-]{1,64}") && ids.add(c.id()), "Criterion IDs must be unique, stable identifiers");
            require(!blank(c.name()) && !blank(c.description()), "Criterion name and description are required");
            require(c.weight() != null && c.weight().signum() > 0 && c.weight().compareTo(BigDecimal.valueOf(100)) <= 0, "Weights must be positive and at most 100");
            require(c.descriptors() != null && c.descriptors().size() == 5 && c.descriptors().stream().noneMatch(RubricService::blank), "Each criterion requires five nonblank descriptors for scores 0..4");
            total = total.add(c.weight());
        }
        require(total.compareTo(BigDecimal.valueOf(100)) == 0, "Criterion weights must total 100");
        require(request.classifications() != null && !request.classifications().isEmpty() && request.classifications().size() <= 50, "Provide 1..50 classifications");
        BigDecimal previous = null;
        Set<String> labels = new HashSet<>();
        for (Classification c : request.classifications()) {
            require(c != null && !blank(c.label()) && labels.add(c.label()), "Classification labels must be nonblank and unique");
            require(c.minScore() != null && c.minScore().signum() >= 0 && c.minScore().compareTo(BigDecimal.TEN) <= 0, "Thresholds must be within 0..10");
            require(previous == null ? c.minScore().signum() == 0 : c.minScore().compareTo(previous) > 0, "Thresholds must start at zero and strictly ascend");
            previous = c.minScore();
        }
    }
    /** Validates AI output IDs/count and bounds; also usable with a previously captured snapshot. */
    public Result calculate(RubricDefinition definition, Map<String, Double> scores) {
        validate(new Update(0L, definition.title(), definition.criteria(), definition.classifications()));
        Set<String> ids = new HashSet<>();
        definition.criteria().forEach(c -> ids.add(c.id()));
        require(scores != null && scores.keySet().equals(ids), "Scores must contain exactly the configured criterion IDs and count");
        Map<String, BigDecimal> contributions = new LinkedHashMap<>();
        BigDecimal sum = BigDecimal.ZERO;
        for (Criterion c : definition.criteria()) {
            Double value = scores.get(c.id());
            require(value != null && Double.isFinite(value) && value >= 0 && value <= 4, "Criterion scores must be finite numbers within 0..4");
            BigDecimal contribution = BigDecimal.valueOf(value).multiply(c.weight()).divide(BigDecimal.valueOf(40));
            contributions.put(c.id(), contribution);
            sum = sum.add(contribution);
        }
        BigDecimal score = sum.setScale(1, RoundingMode.HALF_UP);
        String classification = definition.classifications().get(0).label();
        for (Classification c : definition.classifications()) if (score.compareTo(c.minScore()) >= 0) classification = c.label();
        return new Result(score, classification, definition.revision(), Collections.unmodifiableMap(contributions));
    }
}
