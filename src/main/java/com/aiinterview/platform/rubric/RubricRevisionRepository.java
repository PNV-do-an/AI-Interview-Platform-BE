package com.aiinterview.platform.rubric;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface RubricRevisionRepository extends JpaRepository<RubricRevision, Long> {
    Optional<RubricRevision> findFirstByArchetypeOrderByRevisionDesc(String archetype);
}
