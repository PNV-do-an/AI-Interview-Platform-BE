package com.aiinterview.platform.common.exception;

/**
 * Không có dòng giá hiệu lực cho {@code (provider, model, unit)} của feature.
 *
 * <p>Mốc 1 chỉ cần ném lỗi; việc map sang HTTP 503 {@code PRICE_NOT_CONFIGURED}
 * thuộc mốc sau khi khung chung được nối vào controller.</p>
 */
public class AiPriceNotConfiguredException extends RuntimeException {

    public static final String CODE = "PRICE_NOT_CONFIGURED";

    public AiPriceNotConfiguredException(String message) {
        super(message);
    }
}
