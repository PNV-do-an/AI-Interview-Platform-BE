package com.aiinterview.platform.model.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Log mọi lần gọi provider (mỗi attempt một dòng), kể cả shadow/admin free.
 *
 * <p>{@code user} có thể null cho chi phí hệ thống; {@code outcome} ví dụ
 * SUCCESS/FAILED/SHADOW; {@code mode} là billing mode tại thời điểm gọi.</p>
 */
@Entity
@Table(name = "ai_usage_log", indexes = {
        @Index(name = "idx_ai_usage_log_request", columnList = "request_id"),
        @Index(name = "idx_ai_usage_log_feature", columnList = "feature_code")
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiUsageLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_id", length = 64, nullable = false)
    private String requestId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(name = "feature_code", length = 60, nullable = false)
    private String featureCode;

    @Column(nullable = false)
    @Builder.Default
    private Integer attempt = 1;

    @Column(name = "sub_call_index", nullable = false)
    @Builder.Default
    private Integer subCallIndex = 0;

    @Column(length = 20)
    private String provider;

    @Column(length = 80)
    private String model;

    @Column(name = "input_tokens")
    private Integer inputTokens;

    @Column(name = "output_tokens")
    private Integer outputTokens;

    /** Chi phí thật provider của attempt này (µc). */
    @Column(name = "provider_cost_micro")
    private Long providerCostMicro;

    /** Tiền thực thu user của attempt này; chỉ attempt thắng > 0. */
    @Column(name = "billed_micro")
    private Long billedMicro;

    /** Số "đáng lẽ trừ" khi SHADOW. */
    @Column(name = "would_charge_micro")
    private Long wouldChargeMicro;

    @Column(length = 30)
    private String outcome;

    @Column(name = "finish_reason", length = 60)
    private String finishReason;

    @Column(length = 20)
    private String mode;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "usage_estimated", nullable = false)
    @Builder.Default
    private boolean usageEstimated = false;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        if (attempt == null) attempt = 1;
        if (subCallIndex == null) subCallIndex = 0;
    }
}
