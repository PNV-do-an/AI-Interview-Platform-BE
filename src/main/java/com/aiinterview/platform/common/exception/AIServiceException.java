package com.aiinterview.platform.common.exception;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;

public class AIServiceException extends RuntimeException {

    private final String provider;
    private final String model;
    private final Integer providerStatus;
    private final String providerErrorCode;
    private final String providerErrorType;
    private final boolean retryable;

    public AIServiceException(String message) {
        this(message, null, null, null, null, null, null, false);
    }

    public AIServiceException(String message, Throwable cause) {
        this(message, cause, providerOf(message), modelOf(message), statusOf(cause), errorCodeOf(cause), typeOf(cause), retryableOf(cause));
    }

    public AIServiceException(String message, Throwable cause, String provider, String model,
                              Integer providerStatus, String providerErrorCode,
                              String providerErrorType, boolean retryable) {
        super(message, cause);
        this.provider = provider;
        this.model = model;
        this.providerStatus = providerStatus;
        this.providerErrorCode = providerErrorCode;
        this.providerErrorType = providerErrorType;
        this.retryable = retryable;
    }

    public String getProvider() { return provider; }
    public String getModel() { return model; }
    public Integer getProviderStatus() { return providerStatus; }
    public String getProviderErrorCode() { return providerErrorCode; }
    public String getProviderErrorType() { return providerErrorType; }
    public boolean isRetryable() { return retryable; }

    private static Integer statusOf(Throwable cause) {
        return cause instanceof HttpStatusCodeException http ? http.getStatusCode().value() : null;
    }

    private static String providerOf(String message) {
        if (message == null) return null;
        if (message.toLowerCase().contains("gemini")) return "gemini";
        if (message.toLowerCase().contains("openai")) return "openai";
        return null;
    }

    private static String modelOf(String message) {
        if (message == null) return null;
        int start = message.indexOf("model=");
        if (start < 0) return null;
        start += "model=".length();
        int end = message.indexOf(':', start);
        if (end < 0) end = message.length();
        String model = message.substring(start, end).trim();
        return model.isBlank() ? null : model;
    }

    private static String typeOf(Throwable cause) {
        return cause instanceof ResourceAccessException ? "NETWORK_OR_TIMEOUT" : "UPSTREAM_ERROR";
    }

    private static boolean retryableOf(Throwable cause) {
        Integer status = statusOf(cause);
        return status == null || status == 408 || status == 429 || status >= 500;
    }

    private static String errorCodeOf(Throwable cause) {
        if (!(cause instanceof HttpStatusCodeException http)) return null;
        try {
            JsonNode root = new ObjectMapper().readTree(http.getResponseBodyAsString());
            JsonNode error = root.path("error");
            if (error.isTextual()) return error.asText();
            if (error.hasNonNull("status")) return error.get("status").asText();
            if (error.hasNonNull("code")) return error.get("code").asText();
            if (root.hasNonNull("status")) return root.get("status").asText();
        } catch (Exception ignored) {
            // Provider response is not guaranteed to be JSON.
        }
        return null;
    }
}
