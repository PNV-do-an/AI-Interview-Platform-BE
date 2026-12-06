package com.aiinterview.platform.model.dto.response;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Sức khoẻ AI Engine cho thẻ "Hạ tầng kết nối AI" (spec 007 mở rộng).
 * Mọi số liệu lấy từ cấu hình thật, {@code ai_usage_log} 24 giờ gần nhất và pool DB hiện tại.
 */
@Data
@Builder
public class AiHealthResponse {

    /** Có API key provider trong cấu hình server hay không. */
    private boolean providerConfigured;
    private String provider;
    private String model;
    /** Model đang được áp cho các feature chấm điểm (sau khi map từ ai.evaluatorModel). */
    private String evaluatorModel;

    /** Số request khác nhau (distinct requestId) trong 24h. */
    private long requestCount24h;
    /** Số lượt gọi provider thành công (mỗi attempt một dòng). */
    private long successCount24h;
    /** Số lượt gọi thất bại/không thành công trong 24h. */
    private long failureCount24h;
    private Double avgLatencyMs24h;
    private long inputTokens24h;
    private long outputTokens24h;

    private int dbPoolActive;
    private int dbPoolIdle;
    private int dbPoolTotal;

    private boolean interviewEnabled;
    private boolean sttEnabled;
    private LocalDateTime checkedAt;
}
