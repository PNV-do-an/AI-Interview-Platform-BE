package com.aiinterview.platform.model.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Sổ cái credit mới (µc). Mỗi dòng là một bút toán có dấu.
 *
 * <p>Unique {@code (request_id, entry_type)} bảo đảm mỗi request tối đa một
 * RESERVE và một USAGE/REFUND/EXPIRE. {@code idempotency_key} unique (nullable)
 * chống tạo reservation trùng khi client retry.</p>
 */
@Entity
@Table(name = "ai_credit_tx",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_ai_credit_tx_request_entry",
                        columnNames = {"request_id", "entry_type"}),
                @UniqueConstraint(name = "uk_ai_credit_tx_user_idempotency",
                        columnNames = {"user_id", "idempotency_key"})
        },
        indexes = {
                @Index(name = "idx_ai_credit_tx_request", columnList = "request_id"),
                @Index(name = "idx_ai_credit_tx_user", columnList = "user_id"),
                @Index(name = "idx_ai_credit_tx_status_expires", columnList = "status,expires_at")
        })
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiCreditTx {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** requestId do server sinh (UUID) hoặc key tổng hợp cho GRANT. */
    @Column(name = "request_id", length = 64, nullable = false)
    private String requestId;

    @Column(name = "idempotency_key", length = 120)
    private String idempotencyKey;

    /** GRANT | RESERVE | USAGE | REFUND | EXPIRE | SHORTFALL */
    @Column(name = "entry_type", length = 20, nullable = false)
    private String entryType;

    /** Số có dấu: cộng khi hoàn/grant, trừ khi giữ chỗ/trừ thêm. */
    @Column(name = "amount_micro", nullable = false)
    private Long amountMicro;

    @Column(name = "balance_after_micro", nullable = false)
    private Long balanceAfterMicro;

    /** RESERVED | SETTLED | REFUNDED | EXPIRED | GRANTED | SHORTFALL */
    @Column(length = 20, nullable = false)
    private String status;

    /** JSON đơn giá tại thời điểm giao dịch; null với GRANT/REFUND/EXPIRE. */
    @Lob
    @Column(name = "price_snapshot", columnDefinition = "TEXT")
    private String priceSnapshot;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Column(name = "period", length = 7)
    private String period;

    @Builder.Default
    @Column(name = "grant_reserved_micro", nullable = false)
    private Long grantReservedMicro = 0L;

    @Builder.Default
    @Column(name = "paid_reserved_micro", nullable = false)
    private Long paidReservedMicro = 0L;

    @Builder.Default
    @Column(name = "shortfall_micro", nullable = false)
    private Long shortfallMicro = 0L;

    @Column(name = "requested_billed_micro")
    private Long requestedBilledMicro;

    @Column(name = "provider_cost_micro")
    private Long providerCostMicro;

    @Lob
    @Column(name = "response_payload", columnDefinition = "LONGTEXT")
    private String responsePayload;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "feature_code", length = 60)
    private String featureCode;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}
