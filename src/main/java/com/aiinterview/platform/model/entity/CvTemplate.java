package com.aiinterview.platform.model.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Mẫu CV do admin quản lý. {@code id} là khóa ổn định được lưu trong
 * {@code generated_cvs.template_id}; không đổi sau khi tạo.
 */
@Entity
@Table(name = "cv_templates")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CvTemplate {

    @Id
    @Column(name = "id", length = 50, nullable = false)
    private String id;

    @Column(name = "name", length = 120, nullable = false)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

    /** Layout FE dùng để render preview: classic | modern | minimal | editorial | sidebar | executive. */
    @Column(name = "layout_key", length = 50, nullable = false)
    @Builder.Default
    private String layoutKey = "modern";

    @Column(name = "active", nullable = false)
    @Builder.Default
    private Boolean active = true;

    @Column(name = "sort_order", nullable = false)
    @Builder.Default
    private Integer sortOrder = 0;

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
