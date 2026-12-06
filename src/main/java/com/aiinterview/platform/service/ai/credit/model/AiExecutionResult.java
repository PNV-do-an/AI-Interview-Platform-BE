package com.aiinterview.platform.service.ai.credit.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Kết quả một lần chạy khung AI: giá trị nghiệp vụ + số liệu đo được.
 *
 * <p>{@code billedMicro} chỉ tính cho lần thử tạo ra {@code value}; {@code
 * providerCostMicro} là tổng chi phí của <b>mọi</b> attempt (Q-g).</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiExecutionResult<T> {

    /** Giá trị đã validate của feature. */
    private T value;

    /** Tiền thực thu người dùng (µc); 0 khi SHADOW hoặc feature không tính tiền. */
    private long billedMicro;

    /** Chi phí thật trả provider của mọi attempt (µc). */
    private long providerCostMicro;

    /**
     * Số tiền "đáng lẽ trừ" khi SHADOW (µc); 0 khi ENFORCE hoặc feature không tính tiền.
     * Dùng cho header {@code X-AI-Credits-Shadow}.
     */
    private long wouldChargeMicro;

    /** Số µc đã giữ chỗ cho request này; 0 khi SHADOW/không tính tiền. */
    private long reservedMicro;

    /** Số dư sau settle (µc); {@code -1} khi không settle (SHADOW, không tính tiền). */
    @Builder.Default
    private long balanceAfterMicro = -1L;

    /** Phiên bản bảng giá đã áp (id dòng giá), dùng cho header {@code X-AI-Price-Version}. */
    private String priceVersion;

    /** Số lần đã gọi provider (1..maxAttempts). */
    private int attempts;

    /** requestId do server sinh ở filter; mọi bản ghi dùng chung giá trị này. */
    private String requestId;

    /** Billing mode hiệu lực: {@code ENFORCE} hoặc {@code SHADOW}. */
    private String mode;

    private boolean idempotentReplay;
    private boolean settlementPending;
}
