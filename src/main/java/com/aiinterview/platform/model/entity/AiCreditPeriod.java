package com.aiinterview.platform.model.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Hạn mức credit theo kỳ tháng {@code YYYY-MM} của một user.
 *
 * <p>Grant cấp đầu kỳ, {@code grantUsedMicro} là phần đã trừ từ grant (trừ trước),
 * {@code paidUsedMicro} là phần đã trừ từ số dư mua (bị chặn bởi monthly cap).</p>
 */
@Entity
@Table(name = "ai_credit_period", uniqueConstraints = {
        @UniqueConstraint(name = "uk_ai_credit_period_user_period", columnNames = {"user_id", "period"})
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiCreditPeriod {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** Định dạng YYYY-MM. */
    @Column(length = 7, nullable = false)
    private String period;

    @Column(name = "granted_micro", nullable = false)
    @Builder.Default
    private Long grantedMicro = 0L;

    @Column(name = "grant_used_micro", nullable = false)
    @Builder.Default
    private Long grantUsedMicro = 0L;

    @Column(name = "paid_used_micro", nullable = false)
    @Builder.Default
    private Long paidUsedMicro = 0L;

    @Column(name = "grant_held_micro", nullable = false)
    @Builder.Default
    private Long grantHeldMicro = 0L;

    @Column(name = "paid_held_micro", nullable = false)
    @Builder.Default
    private Long paidHeldMicro = 0L;

    @Column(name = "grant_expired_micro", nullable = false)
    @Builder.Default
    private Long grantExpiredMicro = 0L;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
        initDefaults();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
        initDefaults();
    }

    private void initDefaults() {
        if (grantedMicro == null) grantedMicro = 0L;
        if (grantUsedMicro == null) grantUsedMicro = 0L;
        if (paidUsedMicro == null) paidUsedMicro = 0L;
        if (grantHeldMicro == null) grantHeldMicro = 0L;
        if (paidHeldMicro == null) paidHeldMicro = 0L;
        if (grantExpiredMicro == null) grantExpiredMicro = 0L;
    }
}
