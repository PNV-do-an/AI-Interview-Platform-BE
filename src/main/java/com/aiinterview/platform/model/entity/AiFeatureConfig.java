package com.aiinterview.platform.model.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Cấu hình theo từng chức năng AI (server-side, client không ghi đè được).
 */
@Entity
@Table(name = "ai_feature_config")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiFeatureConfig {

    @Id
    @Column(name = "feature_code", length = 60, nullable = false)
    private String featureCode;

    @Column(length = 20)
    private String provider;

    @Column(length = 80)
    private String model;

    @Lob
    @Column(name = "system_prompt", columnDefinition = "TEXT")
    private String systemPrompt;

    @Column(name = "max_output_tokens")
    private Integer maxOutputTokens;

    @Column(name = "max_input_tokens")
    private Integer maxInputTokens;

    @Column(name = "max_attempts")
    private Integer maxAttempts;

    private Double temperature;

    @Column(nullable = false)
    @Builder.Default
    private boolean chargeable = false;

    /** OFF | SHADOW | ENFORCE */
    @Column(name = "billing_mode", length = 16, nullable = false)
    @Builder.Default
    private String billingMode = "SHADOW";

    /** Pricing strategy, independent of rollout/enforcement billingMode. */
    @Column(name = "billing_type", length = 16, nullable = false)
    @Builder.Default
    private String billingType = "METERED";

    @Column(nullable = false)
    @Builder.Default
    private boolean enabled = true;

    @Column(name = "price_key", length = 80)
    private String priceKey;

    @Column(name = "config_version")
    @Builder.Default
    private Integer configVersion = 1;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void touch() {
        updatedAt = LocalDateTime.now();
        if (configVersion == null) configVersion = 1;
    }
}
