package com.aiinterview.platform.service.ai.credit.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Đơn giá đã resolve tại thời điểm request (bất biến trong suốt request).
 *
 * <p>Ưu tiên METERED khi có đủ dòng {@code TEXT_INPUT}/{@code TEXT_OUTPUT};
 * nếu không có thì fallback về {@code FIXED_REQUEST} của feature. Snapshot JSON
 * của object này được lưu vào {@code ai_credit_tx.price_snapshot} để đọc lại
 * giao dịch cũ không phụ thuộc bảng giá hiện tại.</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiResolvedPrice {

    public static final String BILLING_METERED = "METERED";
    public static final String BILLING_FIXED = "FIXED";

    private String featureCode;

    private String provider;

    private String model;

    /** {@link #BILLING_METERED} hoặc {@link #BILLING_FIXED}. */
    private String billingType;

    /** Giá cố định (µc) khi {@code billingType=FIXED}. */
    @Builder.Default
    private long fixedMicro = 0L;

    private Long fixedPriceId;

    private Long inputPriceId;

    private Long outputPriceId;

    private Long audioPriceId;

    private Instant audioEffectiveFrom;

    /** Provider usage unit, independent of the user billing strategy. */
    @Builder.Default
    private String usageUnit = "TEXT";

    private long inputRateMicroPerToken;

    private long outputRateMicroPerToken;

    private long audioRateMicroPerSecond;

    private Instant fixedEffectiveFrom;

    private Instant inputEffectiveFrom;

    private Instant outputEffectiveFrom;

    public boolean isFixedRequest() {
        return BILLING_FIXED.equals(billingType);
    }
}
