package com.aiinterview.platform.rubric;

import com.aiinterview.platform.model.enums.QuestionArchetype;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Immutable public contract shared with scoring callers. Descriptor indices correspond to scores 0..4. */
public record RubricDefinition(QuestionArchetype archetype, long revision, String title,
        List<Criterion> criteria, List<Classification> classifications, Instant updatedAt) {
    public RubricDefinition {
        criteria = List.copyOf(criteria);
        classifications = List.copyOf(classifications);
    }
    public record Criterion(String id, String name, String description, BigDecimal weight, List<String> descriptors) {
        public Criterion { if (descriptors != null) descriptors = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(descriptors)); }
    }
    public record Classification(String label, BigDecimal minScore) {}
    public record Update(Long expectedRevision, String title, List<Criterion> criteria, List<Classification> classifications) {}
    public record Preview(Map<String, Double> scores) {}
    public record Result(BigDecimal score, String classification, long revision, Map<String, BigDecimal> contributions) {}
}
