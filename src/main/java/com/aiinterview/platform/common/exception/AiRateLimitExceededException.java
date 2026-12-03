package com.aiinterview.platform.common.exception;

/**
 * Vượt hạn mức số request AI trên mỗi user + feature trong một phút (AC-RATE-01).
 *
 * <p>Map HTTP 429 kèm header {@code Retry-After}; không gọi provider, không trừ credit.</p>
 */
public class AiRateLimitExceededException extends RuntimeException {

    public static final String CODE = "AI_RATE_LIMITED";

    private final String featureCode;
    private final int limitPerMinute;
    private final int retryAfterSeconds;

    public AiRateLimitExceededException(String featureCode, int limitPerMinute, int retryAfterSeconds) {
        super("Vượt hạn mức " + limitPerMinute + " request/phút cho chức năng " + featureCode
                + "; thử lại sau " + retryAfterSeconds + " giây");
        this.featureCode = featureCode;
        this.limitPerMinute = limitPerMinute;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public String getCode() {
        return CODE;
    }

    public String getFeatureCode() {
        return featureCode;
    }

    public int getLimitPerMinute() {
        return limitPerMinute;
    }

    public int getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
