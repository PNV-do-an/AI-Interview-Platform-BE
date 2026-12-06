package com.aiinterview.platform.common.exception;

/**
 * Số dư không đủ để giữ chỗ cho request AI.
 *
 * <p>Giữ các con số cần cho body lỗi 402 ở mốc sau: {@code requiredMicro},
 * {@code availableMicro}, {@code featureCode}.</p>
 */
public class AiCreditInsufficientException extends RuntimeException {

    public static final String CODE = "AI_CREDIT_INSUFFICIENT";

    private final long requiredMicro;
    private final long availableMicro;
    private final String featureCode;

    public AiCreditInsufficientException(long requiredMicro, long availableMicro, String featureCode) {
        super("Không đủ credit: cần " + requiredMicro + " µc, hiện có " + availableMicro
                + " µc (feature " + featureCode + ")");
        this.requiredMicro = requiredMicro;
        this.availableMicro = availableMicro;
        this.featureCode = featureCode;
    }

    public long getRequiredMicro() {
        return requiredMicro;
    }

    public long getAvailableMicro() {
        return availableMicro;
    }

    public String getFeatureCode() {
        return featureCode;
    }
}
