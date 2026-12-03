package com.aiinterview.platform.common.exception;

/**
 * Dữ liệu thô vượt {@code max_input_tokens} của feature (AC-RESERVE-07).
 *
 * <p>Chặn <b>trước</b> khi reserve và trước khi gọi provider để không tốn credit
 * cho input quá lớn. Mốc 2a chỉ chuẩn bị ngoại lệ + ánh xạ HTTP 400; việc kiểm tra
 * thực tế được nối vào khung khi các call site chuyển sang (M2b).</p>
 */
public class AiInputTooLargeException extends RuntimeException {

    public static final String CODE = "AI_INPUT_TOO_LARGE";

    private final String featureCode;
    private final long estimatedTokens;
    private final int maxInputTokens;

    public AiInputTooLargeException(String featureCode, long estimatedTokens, int maxInputTokens) {
        super("Dữ liệu đầu vào vượt giới hạn của chức năng " + featureCode
                + ": ước tính " + estimatedTokens + " token > " + maxInputTokens + " token");
        this.featureCode = featureCode;
        this.estimatedTokens = estimatedTokens;
        this.maxInputTokens = maxInputTokens;
    }

    public String getCode() {
        return CODE;
    }

    public String getFeatureCode() {
        return featureCode;
    }

    public long getEstimatedTokens() {
        return estimatedTokens;
    }

    public int getMaxInputTokens() {
        return maxInputTokens;
    }
}
