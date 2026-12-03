package com.aiinterview.platform.model.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Số dư credit hiện tại của một user (µc). Chỉ được sửa trong transaction ngắn
 * có khoá bi quan trên chính dòng này.
 */
@Entity
@Table(name = "ai_credit_balance")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiCreditBalance {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(name = "balance_micro", nullable = false)
    @Builder.Default
    private Long balanceMicro = 0L;

    @Version
    private Long version;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void touch() {
        updatedAt = LocalDateTime.now();
        if (balanceMicro == null) balanceMicro = 0L;
    }
}
