package com.aiinterview.platform.model.entity;

import com.aiinterview.platform.model.enums.PayosPurpose;
import com.aiinterview.platform.model.enums.PayosStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "payos_transactions", indexes = {
        @Index(name = "idx_payos_order_code", columnList = "order_code", unique = true),
        @Index(name = "idx_payos_user", columnList = "user_id")
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PayosTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** Mã đơn hàng gửi cho payOS (integer, duy nhất). */
    @Column(name = "order_code", nullable = false, unique = true)
    private Long orderCode;

    @Column(nullable = false)
    private Long amount;

    @Column(length = 20)
    private String description;

    /**
     * Muc dich giao dich. Ban ghi cu (truoc khi bo nap tien) co the de null — duoc coi la
     * {@link PayosPurpose#TOPUP} khi doi soat.
     */
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private PayosPurpose purpose;

    /** ID don hang khi purpose = ORDER. */
    @Column(name = "reference_id")
    private Long referenceId;

    /** NORMAL | ADVANCED khi purpose = PLAN. */
    @Column(name = "plan_code", length = 20)
    private String planCode;

    /** MONTHLY | YEARLY khi purpose = PLAN. */
    @Column(name = "billing_cycle", length = 20)
    private String billingCycle;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private PayosStatus status = PayosStatus.PENDING;

    @Column(name = "payment_link_id", length = 64)
    private String paymentLinkId;

    @Column(length = 64)
    private String reference;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        createdAt = now;
        updatedAt = now;
        if (status == null) status = PayosStatus.PENDING;
        if (amount == null) amount = 0L;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
