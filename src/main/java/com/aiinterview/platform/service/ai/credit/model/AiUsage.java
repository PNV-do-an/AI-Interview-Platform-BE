package com.aiinterview.platform.service.ai.credit.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Số token provider báo về cho một lần gọi.
 *
 * <p>Thiếu khối usage ở provider = {@code usage == null}; tầng trên phải
 * fail-closed (không settle theo ước tính).</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiUsage {

    private Integer promptTokens;

    private Integer completionTokens;

    private Integer totalTokens;

    /** Tổng token dùng để đối soát khi provider không trả {@code total}. */
    public int totalOrSum() {
        if (totalTokens != null) {
            return totalTokens;
        }
        return nz(promptTokens) + nz(completionTokens);
    }

    private static int nz(Integer value) {
        return value == null ? 0 : value;
    }
}
