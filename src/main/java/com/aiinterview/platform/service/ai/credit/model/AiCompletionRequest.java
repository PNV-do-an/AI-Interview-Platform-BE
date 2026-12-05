package com.aiinterview.platform.service.ai.credit.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Một lần gọi provider AI ở tầng transport.
 *
 * <p>Đây là request "thuần" (không retry, không đọc DB). Mốc 1 chỉ dùng nội bộ
 * trong {@code OpenAiClient.complete}; các service nghiệp vụ sẽ chuyển sang
 * dùng khung chung ở mốc sau.</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiCompletionRequest {

    /** Server-selected provider; null preserves legacy global configuration. */
    private String provider;

    /** Prompt hệ thống (luật/schema), có thể null với các call site cũ. */
    private String systemPrompt;

    /** Dữ liệu thô của người dùng (CV text, JD text, câu hỏi...). */
    private String userPrompt;

    /** Model do server quyết định (không lấy từ client). */
    private String model;

    /** Trần token output của feature. */
    private Integer maxOutputTokens;

    /** Nhiệt độ sampling của feature. */
    private Double temperature;

    /** Ví dụ {@code json_object}; null = provider mặc định. */
    private String responseFormat;

    private byte[] audioData;

    private String audioFilename;
}
