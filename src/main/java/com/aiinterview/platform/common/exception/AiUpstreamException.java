package com.aiinterview.platform.common.exception;

/**
 * Request AI thất bại ở phía provider hoặc ở tầng đo usage; đã hoàn 100% reservation.
 *
 * <p>{@code code} cho phép phân biệt nguyên nhân gốc trong {@code detail.code}:
 * {@link #CODE} (provider lỗi/timeout/bị chặn nội dung), {@link #CODE_USAGE_MISSING}
 * (provider không trả usage — fail-closed theo AC-METERING-03).</p>
 *
 * <p>{@code causeCode} là mã của lần thử cuối ({@code AI_INVALID_OUTPUT},
 * {@code AI_TRUNCATED}, {@code AI_CONTENT_BLOCKED}) để đối soát.</p>
 */
public class AiUpstreamException extends RuntimeException {

    public static final String CODE = "AI_UPSTREAM_FAILED";
    public static final String CODE_USAGE_MISSING = "AI_USAGE_MISSING";

    public static final String CAUSE_INVALID_OUTPUT = AiInvalidOutputException.CODE;
    public static final String CAUSE_TRUNCATED = "AI_TRUNCATED";
    public static final String CAUSE_CONTENT_BLOCKED = "AI_CONTENT_BLOCKED";
    public static final String CAUSE_UPSTREAM_ERROR = "AI_UPSTREAM_ERROR";

    private final String code;
    private final String featureCode;
    private final String requestId;
    private final int attempts;
    private final String causeCode;
    private final boolean retryable;
    private final String provider;
    private final String model;
    private final Integer providerStatus;
    private final String providerErrorCode;
    private final String providerErrorType;

    public AiUpstreamException(String code, String featureCode, String requestId, int attempts,
                               String causeCode, String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.featureCode = featureCode;
        this.requestId = requestId;
        this.attempts = attempts;
        this.causeCode = causeCode;
        AIServiceException providerError = cause instanceof AIServiceException aiError ? aiError : null;
        this.retryable = providerError == null ? retryable : providerError.isRetryable();
        this.provider = providerError == null ? null : providerError.getProvider();
        this.model = providerError == null ? null : providerError.getModel();
        this.providerStatus = providerError == null ? null : providerError.getProviderStatus();
        this.providerErrorCode = providerError == null ? null : providerError.getProviderErrorCode();
        this.providerErrorType = providerError == null ? null : providerError.getProviderErrorType();
    }

    public AiUpstreamException(String code, String featureCode, String requestId, int attempts,
                               String causeCode, String message, boolean retryable, Throwable cause,
                               String provider, String model, Integer providerStatus,
                               String providerErrorCode, String providerErrorType) {
        super(message, cause);
        this.code = code;
        this.featureCode = featureCode;
        this.requestId = requestId;
        this.attempts = attempts;
        this.causeCode = causeCode;
        this.retryable = retryable;
        this.provider = provider;
        this.model = model;
        this.providerStatus = providerStatus;
        this.providerErrorCode = providerErrorCode;
        this.providerErrorType = providerErrorType;
    }

    public AiUpstreamException(String code, String featureCode, String requestId, int attempts,
                               String causeCode, String message, boolean retryable) {
        this(code, featureCode, requestId, attempts, causeCode, message, retryable, null);
    }

    public String getCode() {
        return code;
    }

    public String getFeatureCode() {
        return featureCode;
    }

    public String getRequestId() {
        return requestId;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getCauseCode() {
        return causeCode;
    }

    public boolean isRetryable() {
        return retryable;
    }

    public String getProvider() { return provider; }
    public String getModel() { return model; }
    public Integer getProviderStatus() { return providerStatus; }
    public String getProviderErrorCode() { return providerErrorCode; }
    public String getProviderErrorType() { return providerErrorType; }
}
