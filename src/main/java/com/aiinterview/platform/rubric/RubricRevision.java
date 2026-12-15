package com.aiinterview.platform.rubric;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "rubric_revision", uniqueConstraints = @UniqueConstraint(columnNames = {"archetype", "revision"}))
public class RubricRevision {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, updatable = false, length = 32)
    private String archetype;
    @Column(nullable = false, updatable = false)
    private long revision;
    @Lob @Column(nullable = false, updatable = false, columnDefinition = "LONGTEXT")
    private String snapshot;
    protected RubricRevision() {}
    public RubricRevision(RubricDefinition definition, String snapshot) {
        this.archetype = definition.archetype().name();
        this.revision = definition.revision();
        this.snapshot = snapshot;
    }
    public String getSnapshot() { return snapshot; }
}
