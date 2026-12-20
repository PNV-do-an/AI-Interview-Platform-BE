package com.aiinterview.platform.common;

import com.aiinterview.platform.service.ai.credit.model.AiExecutionResult;
import com.aiinterview.platform.service.ai.credit.model.AiUsage;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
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
    public static final String HEADER_INPUT_TOKENS = "X-AI-Input-Tokens";
    public static final String HEADER_OUTPUT_TOKENS = "X-AI-Output-Tokens";
    public static final String HEADER_TOKEN_USAGE = "X-AI-Token-Usage";

    public static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";

    /** Giá trị trùng với {@code AiFeatureConfigService.MODE_SHADOW} (tránh common → service). */
    private static final String MODE_SHADOW = "SHADOW";
    private static final String TOKEN_USAGE_ATTRIBUTE = "aiinterview.tokenUsage";
    private static final String EXECUTION_SEQUENCE_ATTRIBUTE = "aiinterview.executionSequence";
    private static final String CURRENT_EXECUTION_ATTRIBUTE = "aiinterview.currentExecution";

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

    /** Records measured usage from every provider attempt in the current HTTP request. */
    public static void recordUsage(AiUsage usage) {
        HttpServletRequest request = currentRequest();
        if (request == null) return;
        TokenUsageTotals totals = (TokenUsageTotals) request.getAttribute(TOKEN_USAGE_ATTRIBUTE);
        if (totals == null) {
            totals = new TokenUsageTotals();
            request.setAttribute(TOKEN_USAGE_ATTRIBUTE, totals);
        }
        totals.record(usage);
    }

    /** Adds token usage headers before the response body is written. */
    public static void applyTokenUsage(HttpHeaders headers) {
        HttpServletRequest request = currentRequest();
        if (request == null) return;
        TokenUsageTotals totals = (TokenUsageTotals) request.getAttribute(TOKEN_USAGE_ATTRIBUTE);
        if (totals == null || !totals.hasProviderCall()) return;
        if (totals.hasMeasuredUsage()) {
            headers.set(HEADER_INPUT_TOKENS, Long.toString(totals.getInputTokens()));
            headers.set(HEADER_OUTPUT_TOKENS, Long.toString(totals.getOutputTokens()));
        }
        headers.set(HEADER_TOKEN_USAGE, totals.hasUnknownUsage() ? "PARTIAL" : "MEASURED");
    }

    /** requestId server sinh ở {@link RequestIdFilter}; null khi chạy ngoài HTTP request. */
    public static String currentRequestId() {
        HttpServletRequest request = currentRequest();
        if (request == null) return RequestIdFilter.currentRequestId();
        int sequence = nextExecutionSequence(request);
        request.setAttribute(CURRENT_EXECUTION_ATTRIBUTE, sequence);
        String parentId = String.valueOf(request.getAttribute(RequestIdFilter.ATTRIBUTE));
        return sequence == 1 ? parentId : parentId + "-" + sequence;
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
        Object current = request.getAttribute(CURRENT_EXECUTION_ATTRIBUTE);
        if (key != null && current instanceof Integer sequence && sequence > 1) {
            return subCallKey(key, sequence);
        }
        return key;
    }

    private static int nextExecutionSequence(HttpServletRequest request) {
        Object current = request.getAttribute(EXECUTION_SEQUENCE_ATTRIBUTE);
        int sequence = current instanceof Integer value ? value + 1 : 1;
        request.setAttribute(EXECUTION_SEQUENCE_ATTRIBUTE, sequence);
        return sequence;
    }

    private static String subCallKey(String key, int sequence) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest((key + "|" + sequence).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private static final class TokenUsageTotals {
        private long inputTokens;
        private long outputTokens;
        private boolean hasMeasuredUsage;
        private boolean hasUnknownUsage;
        private boolean hasProviderCall;

        private void record(AiUsage usage) {
            hasProviderCall = true;
            if (usage == null || usage.getPromptTokens() == null || usage.getCompletionTokens() == null) {
                hasUnknownUsage = true;
                return;
            }
            inputTokens = Math.addExact(inputTokens, usage.getPromptTokens());
            outputTokens = Math.addExact(outputTokens, usage.getCompletionTokens());
            hasMeasuredUsage = true;
        }

        private long getInputTokens() { return inputTokens; }
        private long getOutputTokens() { return outputTokens; }
        private boolean hasMeasuredUsage() { return hasMeasuredUsage; }
        private boolean hasUnknownUsage() { return hasUnknownUsage; }
        private boolean hasProviderCall() { return hasProviderCall; }
    }

    private static HttpServletRequest currentRequest() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            return servletAttributes.getRequest();
        }
        return null;
    }
}
