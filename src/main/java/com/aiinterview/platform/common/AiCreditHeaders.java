package com.aiinterview.platform.common;

import com.aiinterview.platform.service.ai.credit.model.AiExecutionResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Header credit của khung metering (AC-SETTLE-03 / AC-SHADOW-01).
 *
 * <p>Body {@code ApiResponse} <b>không</b> thay đổi: mọi số liệu credit đi qua header
 * để frontend hiện tại không bị ảnh hưởng. Controller chỉ cần gọi
 * {@link #apply(HttpServletResponse, AiExecutionResult)} một lần sau khi service trả về.</p>
 *
 * <p>Cũng là nơi duy nhất đọc {@code requestId} (từ MDC của {@link RequestIdFilter}) và
 * {@code Idempotency-Key} (header tuỳ chọn của client) để service truyền vào khung mà
 * không phải nhận thêm tham số HTTP.</p>
 */
public final class AiCreditHeaders {

    public static final String HEADER_CHARGED = "X-AI-Credits-Charged";
    public static final String HEADER_RESERVED = "X-AI-Credits-Reserved";
    public static final String HEADER_BALANCE = "X-AI-Credits-Balance";
    public static final String HEADER_PRICE_VERSION = "X-AI-Price-Version";
    public static final String HEADER_SHADOW = "X-AI-Credits-Shadow";

    public static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";

    /** Giá trị trùng với {@code AiFeatureConfigService.MODE_SHADOW} (tránh common → service). */
    private static final String MODE_SHADOW = "SHADOW";

    private AiCreditHeaders() {
    }

    /**
     * Gắn số liệu credit của request vào response. Không ghi header nào có giá trị
     * "không xác định" để client không hiểu nhầm là 0.
     */
    public static void apply(HttpServletResponse response, AiExecutionResult<?> result) {
        if (response == null || result == null) {
            return;
        }
        if (result.isIdempotentReplay()) response.setHeader("X-Idempotent-Replay", "true");
        if (result.isSettlementPending()) response.setHeader("X-AI-Settlement-Pending", "true");
        else response.setHeader(HEADER_CHARGED, Long.toString(result.getBilledMicro()));
        response.setHeader(HEADER_RESERVED, Long.toString(result.getReservedMicro()));
        if (result.getBalanceAfterMicro() >= 0) {
            response.setHeader(HEADER_BALANCE, Long.toString(result.getBalanceAfterMicro()));
        }
        if (result.getPriceVersion() != null && !result.getPriceVersion().isBlank()) {
            response.setHeader(HEADER_PRICE_VERSION, result.getPriceVersion());
        }
        if (MODE_SHADOW.equals(result.getMode()) && result.getWouldChargeMicro() > 0) {
            response.setHeader(HEADER_SHADOW, Long.toString(result.getWouldChargeMicro()));
        }
    }

    /** requestId server sinh ở {@link RequestIdFilter}; null khi chạy ngoài HTTP request. */
    public static String currentRequestId() {
        return RequestIdFilter.currentRequestId();
    }

    /**
     * {@code Idempotency-Key} do client gửi (tuỳ chọn). Chỉ trim và trả về; việc
     * validate định dạng {@code 8..64 ký tự} (AC-IDEMP-02) sẽ làm ở lớp vào request.
     */
    public static String currentIdempotencyKey() {
        HttpServletRequest request = currentRequest();
        if (request == null) {
            return null;
        }
        String key = request.getHeader(HEADER_IDEMPOTENCY_KEY);
        return key;
    }

    private static HttpServletRequest currentRequest() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            return servletAttributes.getRequest();
        }
        return null;
    }
}
