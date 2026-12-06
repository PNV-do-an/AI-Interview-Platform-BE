package com.aiinterview.platform.service.ai.credit.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Kết quả settle một request: số thực thu, phần hoàn, phần thiếu và số dư còn lại.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiSettleResult {

    private String requestId;

    /** Tiền thật thu user cho lần thử thắng (µc). */
    private long billedMicro;

    /** Chi phí provider của mọi attempt (µc), không cộng vào billed. */
    private long providerCostMicro;

    /** Phần reservation được hoàn lại (µc). */
    private long refundedMicro;

    /** Phần vượt reservation mà số dư không đủ để trừ (µc) — nợ nền tảng chịu. */
    private long shortfallMicro;

    private long chargedFromGrantMicro;

    private long chargedFromPaidMicro;

    private long balanceAfterMicro;
}
