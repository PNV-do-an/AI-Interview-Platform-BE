package com.aiinterview.platform.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Cấu hình cho credit metering mới ({@code ai.credit.*}).
 *
 * <p>Đơn vị nội bộ là micro-credit (µc): {@code 1 credit = 1_000_000 µc}.</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "ai.credit")
public class AiCreditProperties {

    /** Số credit miễn phí cấp mỗi kỳ tháng. */
    private int monthlyGrantCredits = 20;

    /** Trần số credit trừ từ số dư mua trong một kỳ tháng. */
    private int monthlyCapCredits = 200;

    /** TTL của reservation (giây). */
    private int reservationTtlSeconds = 120;

    /** Thời gian cache bảng giá (giây). */
    private int priceCacheSeconds = 60;

    /** Số request AI tối đa mỗi user + feature trong một phút (AC-RATE-01). */
    private int rateLimitPerMinute = 20;

    /**
     * Bật job dọn reservation treo. Đây là công tắc để test tắt job;
     * {@code AiCreditMaintenanceJob} đọc qua {@code @ConditionalOnProperty}.
     */
    private boolean maintenanceEnabled = true;

    /** Total wall-clock budget; TTL must also cover finalization. */
    private long requestBudgetMs = 90_000;

    public long monthlyGrantMicro() {
        return (long) monthlyGrantCredits * 1_000_000L;
    }

    public long monthlyCapMicro() {
        return (long) monthlyCapCredits * 1_000_000L;
    }

    public long reservationTtl(long overrideSeconds) {
        return overrideSeconds > 0 ? overrideSeconds : reservationTtlSeconds;
    }
}
