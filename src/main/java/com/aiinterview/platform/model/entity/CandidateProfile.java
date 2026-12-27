package com.aiinterview.platform.model.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "candidate_profiles")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CandidateProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    /** Comma-separated skills, used as basis for program suggestions */
    @Column(columnDefinition = "TEXT")
    private String skills;

    private Integer experienceYears;

    @Column(columnDefinition = "TEXT")
    private String summary;

    @Column(columnDefinition = "TEXT")
    private String careerGoal;

    private String cvFileName;

    /** Candidate is ready to receive interview invitations. */
    @Builder.Default
    private Boolean openToWork = true;

    /** Number of times a recruiter or admin opened a candidate application detail. */
    @Builder.Default
    private Integer profileViews = 0;

    /** JSON array of CandidateWorkExperienceDto. */
    @Column(name = "work_experiences", columnDefinition = "TEXT")
    private String workExperiences;

    /** JSON array of CandidateEducationDto. */
    @Column(columnDefinition = "TEXT")
    private String educations;

    /** JSON array of CandidateCertificationDto. */
    @Column(name = "certifications", columnDefinition = "TEXT")
    private String certifications;

    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void onSave() {
        updatedAt = LocalDateTime.now();
    }
}
