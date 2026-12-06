package com.aiinterview.platform.common.exception;

/**
 * Feature AI không dùng được tại thời điểm request.
 *
 * <p>Ba nguồn: chưa có dòng {@code ai_feature_config} ({@link #CODE_DISABLED}),
 * feature bị tắt {@code enabled=false} ({@link #CODE_DISABLED}), hoặc
 * {@code billing_mode=OFF} ({@link #CODE_OFF}). Cả ba đều map HTTP 503 vì đây là
 * lỗi cấu hình phía server, không phải lỗi người dùng.</p>
 */
public class AiFeatureDisabledException extends RuntimeException {

    public static final String CODE_DISABLED = "AI_FEATURE_DISABLED";
    public static final String CODE_OFF = "AI_FEATURE_OFF";

    private final String code;
    private final String featureCode;
    private final String reason;

    private AiFeatureDisabledException(String code, String featureCode, String reason, String message) {
        super(message);
        this.code = code;
        this.featureCode = featureCode;
        this.reason = reason;
    }

    /** Feature bị tắt bằng {@code enabled=false}. */
    public static AiFeatureDisabledException disabled(String featureCode) {
        return new AiFeatureDisabledException(CODE_DISABLED, featureCode, "FEATURE_DISABLED",
                "Chức năng AI đang tạm tắt: " + featureCode);
    }

    /** Feature có {@code billing_mode=OFF}. */
    public static AiFeatureDisabledException off(String featureCode) {
        return new AiFeatureDisabledException(CODE_OFF, featureCode, "BILLING_MODE_OFF",
                "Chức năng AI đang ở chế độ OFF: " + featureCode);
    }

    /** Chưa seed dòng cấu hình cho feature. */
    public static AiFeatureDisabledException notConfigured(String featureCode) {
        return new AiFeatureDisabledException(CODE_DISABLED, featureCode, "NOT_CONFIGURED",
                "Chưa cấu hình chức năng AI: " + featureCode);
    }

    public String getCode() {
        return code;
    }

    public String getFeatureCode() {
        return featureCode;
    }

    public String getReason() {
        return reason;
    }
}
