package com.aiinterview.platform.model.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "user_cv")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserCv {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "file_name")
    private String fileName;

    @Column(name = "file_path")
    private String filePath;

    @Column(name = "raw_text", columnDefinition = "TEXT")
    private String rawText;

    @Column(name = "parsed_skills", columnDefinition = "json")
    private String parsedSkills;

    @Column(name = "parsed_experience", columnDefinition = "json")
    private String parsedExperience;

    @Column(name = "parsed_education", columnDefinition = "json")
    private String parsedEducation;

    @Column(name = "suggested_positions", columnDefinition = "json")
    private String suggestedPositions;

    @Column(name = "knowledge_gaps", columnDefinition = "json")
    private String knowledgeGaps;

    @Column(name = "target_position")
    private String targetPosition;

    /**
     * Vị trí đích chọn từ position_catalog trước khi upload; giá trị được validate với catalog lúc ghi
     * (CvServiceImpl#resolveTargetPosition) chứ không ràng buộc bằng FK cứng.
     *
     * <p>Lưu id thường thay vì {@code @ManyToOne} vì {@code getCv()} (CvServiceImpl:106) **không** có
     * {@code @Transactional} còn {@code spring.jpa.open-in-view: false}: entity repository trả về đã detached,
     * nên đọc association lazy trong {@code toResponse} sẽ ném {@code LazyInitializationException}. Nếu để
     * {@code @ManyToOne} mặc định EAGER thì mỗi lần đọc CV lại join thêm bảng chỉ để lấy id/title, và tiêu đề
     * hiển thị đã có sẵn ở cột {@code target_position}.</p>
     */
    @Column(name = "target_position_id")
    private Long targetPositionId;

    @Column(name = "target_level")
    private String targetLevel;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}