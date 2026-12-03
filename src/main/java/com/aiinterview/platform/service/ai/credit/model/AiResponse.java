package com.aiinterview.platform.service.ai.credit.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Kết quả một lần gọi provider: nội dung + usage + lý do kết thúc.
 *
 * <p>{@code usage} có thể null nếu provider không trả khối usage. Không ném lỗi
 * ở tầng transport: quyết định fail-closed thuộc về tầng metering.</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiResponse {

    private String content;

    private AiUsage usage;

    /** Ví dụ {@code stop}, {@code length}, {@code CONTENT_BLOCKED}. */
    private String finishReason;

    private String model;

    /** {@code openai} hoặc {@code gemini}. */
    private String provider;
}
