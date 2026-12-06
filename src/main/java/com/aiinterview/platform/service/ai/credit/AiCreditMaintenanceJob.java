package com.aiinterview.platform.service.ai.credit;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * Job đối soát reservation treo (AC-RESERVE-03/AC-OPS-01a).
 *
 * <p>Reservation {@code RESERVED} quá {@code expires_at} (mặc định 120 giây) được
 * chuyển {@code EXPIRED} và hoàn 100% số đã giữ. Nhờ đó JVM restart giữa lúc gọi AI
 * (E-03) không làm treo credit của người dùng.</p>
 *
 * <p>{@code @EnableScheduling} đã bật sẵn ở {@code SchedulingConfig} (dùng cho payOS)
 * nên ở đây không khai báo lại. Tắt job bằng {@code ai.credit.maintenance-enabled=false}.</p>
 */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(prefix = "ai.credit", name = "maintenance-enabled", havingValue = "true",
        matchIfMissing = true)
public class AiCreditMaintenanceJob {

    private final CreditLedgerService creditLedgerService;

    /** Chu kỳ mặc định 60 giây, cùng nhịp TTL reservation (INV-5 ≤ 6 phút). */
    @Scheduled(fixedDelayString = "${ai.credit.maintenance-interval-ms:60000}")
    public void expireStaleReservations() {
        int processed;
        try {
            processed = creditLedgerService.expireReservations(LocalDateTime.now());
        } catch (RuntimeException e) {
            // Job chạy lại ở vòng sau; không để lỗi DB một lần làm chết scheduler.
            log.error("ai.credit.maintenance.failed", e);
            return;
        }
        if (processed > 0) {
            log.info("ai.credit.maintenance.done expiredReservations={}", processed);
        }
    }
}
