package com.aiinterview.platform.common.exception;

/**
 * Đã chạm trần credit trừ từ số dư mua trong kỳ tháng hiện tại.
 *
 * <p>Mốc sau sẽ map thành HTTP 429 {@code AI_MONTHLY_CAP_REACHED}.</p>
 */
public class AiCreditMonthlyCapExceededException extends RuntimeException {

    public static final String CODE = "AI_MONTHLY_CAP_REACHED";

    private final long capMicro;
    private final long usedPaidMicro;
    private final String featureCode;

    public AiCreditMonthlyCapExceededException(long capMicro, long usedPaidMicro, String featureCode) {
        super("Đã chạm trần credit tháng: " + usedPaidMicro + "/" + capMicro
                + " µc (feature " + featureCode + ")");
        this.capMicro = capMicro;
        this.usedPaidMicro = usedPaidMicro;
        this.featureCode = featureCode;
    }

    public long getCapMicro() {
        return capMicro;
    }

    public long getUsedPaidMicro() {
        return usedPaidMicro;
    }

    public String getFeatureCode() {
        return featureCode;
    }
}
