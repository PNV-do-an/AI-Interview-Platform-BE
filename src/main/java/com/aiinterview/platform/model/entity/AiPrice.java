package com.aiinterview.platform.model.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDateTime;

/**
 * Một dòng đơn giá theo {@code (provider, model, unit)} có hiệu lực từ một mốc thời gian.
 *
 * <p>Giá cố định cho một feature dùng quy ước {@code provider="internal"},
 * {@code model=featureCode}, {@code unit=FIXED_REQUEST}. Đọc lại giao dịch cũ
 * phải dùng snapshot trong {@code ai_credit_tx}, không join bảng này.</p>
 */
@Entity
@Table(name = "ai_price", uniqueConstraints = {
        @UniqueConstraint(name = "uk_ai_price_key",
                columnNames = {"provider", "model", "unit", "effective_from"})
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiPrice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 20, nullable = false)
    private String provider;

    @Column(length = 80, nullable = false)
    private String model;

    /** TEXT_INPUT | TEXT_OUTPUT | AUDIO_SECOND | FIXED_REQUEST */
    @Column(length = 20, nullable = false)
    private String unit;

    @Column(name = "price_micro_per_unit", nullable = false)
    private Long priceMicroPerUnit;

    /** Giá niêm yết thật của provider, theo một triệu token hoặc một đơn vị của unit. */
    @Column(name = "provider_price_usd_per_million", precision = 18, scale = 6)
    private java.math.BigDecimal providerPriceUsdPerMillion;

    @Column(length = 3, nullable = false)
    @Builder.Default
    private String currency = "USD";

    @Column(name = "pricing_source", length = 500)
    private String pricingSource;

    @Column(name = "pricing_notes", length = 500)
    private String pricingNotes;

    @Column(name = "effective_from", nullable = false)
    private Instant effectiveFrom;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}
