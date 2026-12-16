package com.aiinterview.platform.common.exception;

import com.aiinterview.platform.common.RequestIdFilter;
import com.aiinterview.platform.model.entity.ErrorModel;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(InvalidPasswordException.class)
    public ResponseEntity<?> handleInvalidPassword(InvalidPasswordException ex, HttpServletRequest request) {
        ErrorModel error =  new ErrorModel(401,ex.getMessage(), request.getRequestURL().toString(), LocalDateTime.now(), // base information about bug
                new HashMap<>()); // if any information about bug

        return ResponseEntity .status(401) .body(error);
    }

    @ExceptionHandler(InvalidAccountException.class)
    public ResponseEntity<?> handleInvalidAccount(InvalidAccountException ex, HttpServletRequest request) {
        ErrorModel error = new ErrorModel(401,ex.getMessage(), request.getRequestURL().toString(), LocalDateTime.now(),
                new HashMap<>());
        return ResponseEntity.status(401).body(error);
    }

    @ExceptionHandler(InvalidAccountLockedException.class)
    public ResponseEntity<?> handleInvalidAccountLocked(InvalidAccountLockedException ex,HttpServletRequest request) {
        // Tài khoản bị admin khóa không có lockUntil; Map.of rejected null -> 500 khi đăng nhập.
        Map<String, Object> details = new HashMap<>();
        if (ex.getLockUntil() != null) {
            details.put("lockedUntil", ex.getLockUntil());
        }
        ErrorModel error = new ErrorModel(423,ex.getMessage(), request.getRequestURL().toString(), LocalDateTime.now(),
                details);
        return ResponseEntity.status(423).body(error);
    }

    @ExceptionHandler(EmailAlreadyRegisteredException.class)
    public ResponseEntity<?> handleEmailAlreadyRegistered(EmailAlreadyRegisteredException ex, HttpServletRequest request) {
        ErrorModel error = new ErrorModel(409, ex.getMessage(), request.getRequestURL().toString(), LocalDateTime.now(),
                new HashMap<>());
        return ResponseEntity.status(409).body(error);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        Map<String, Object> fieldErrors = new HashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.put(error.getField(), error.getDefaultMessage());
        }
        ErrorModel error = new ErrorModel(400, "Dữ liệu không hợp lệ", request.getRequestURL().toString(), LocalDateTime.now(),
                fieldErrors);
        return ResponseEntity.status(400).body(error);
    }

    /** Constraint violations on method parameters (@Validated + @Min/@Max on @RequestParam). */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<?> handleConstraintViolation(ConstraintViolationException ex, HttpServletRequest request) {
        Map<String, Object> details = new HashMap<>();
        ex.getConstraintViolations().forEach(v -> details.put(lastPathNode(v.getPropertyPath().toString()), v.getMessage()));
        ErrorModel error = new ErrorModel(400, "Dữ liệu không hợp lệ", request.getRequestURL().toString(),
                LocalDateTime.now(), details);
        return ResponseEntity.status(400).body(error);
    }

    /** Built-in controller parameter validation failure (Spring 6.1 path, no @Validated on the class). */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<?> handleMethodValidation(HandlerMethodValidationException ex, HttpServletRequest request) {
        Map<String, Object> details = new HashMap<>();
        ex.getAllValidationResults().forEach(result -> result.getResolvableErrors().forEach(error -> {
            String[] codes = error.getCodes();
            String key = codes != null && codes.length > 0 ? codes[0] : "invalid";
            details.put(key, error.getDefaultMessage());
        }));
        ErrorModel error = new ErrorModel(400, "Dữ liệu không hợp lệ", request.getRequestURL().toString(),
                LocalDateTime.now(), details);
        return ResponseEntity.status(400).body(error);
    }

    /** A query/path parameter cannot be converted — e.g. status=FOO, role=ROLE_FOO. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<?> handleTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        Map<String, Object> details = new HashMap<>();
        details.put("parameter", ex.getName());
        details.put("rejectedValue", ex.getValue());
        Class<?> targetType = ex.getRequiredType();
        if (targetType != null && targetType.isEnum()) {
            details.put("allowedValues", Arrays.stream(targetType.getEnumConstants())
                    .map(Object::toString).toList());
        }
        String message = "Tham số '" + ex.getName() + "' không hợp lệ"
                + (targetType != null && targetType.isEnum()
                ? ". Giá trị được phép: " + details.get("allowedValues") : "");
        ErrorModel error = new ErrorModel(400, message, request.getRequestURL().toString(),
                LocalDateTime.now(), details);
        return ResponseEntity.status(400).body(error);
    }

    private static String lastPathNode(String path) {
        int dot = path.lastIndexOf('.');
        return dot >= 0 ? path.substring(dot + 1) : path;
    }

    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<?> handleBadRequest(BadRequestException ex, HttpServletRequest request) {
        ErrorModel error = new ErrorModel(400, ex.getMessage(), request.getRequestURL().toString(), LocalDateTime.now(),
                new HashMap<>());
        return ResponseEntity.status(400).body(error);
    }

    /** Settings values violate a business rule (spec 007: block at write with 422 + per-key messages). */
    @ExceptionHandler(SettingsValidationException.class)
    public ResponseEntity<?> handleSettingsValidation(SettingsValidationException ex, HttpServletRequest request) {
        ErrorModel error = new ErrorModel(422, ex.getMessage(), request.getRequestURL().toString(),
                LocalDateTime.now(), new HashMap<>(ex.getViolations()));
        return ResponseEntity.status(422).body(error);
    }

    /**
     * Đúng quyền chung nhưng không phải chủ bản ghi (spec 012: id phiên của người khác → 403).
     * Không dùng 404 vì sẽ xác nhận với caller rằng phiên đó tồn tại.
     */
    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<?> handleForbidden(ForbiddenException ex, HttpServletRequest request) {
        ErrorModel error = new ErrorModel(403, ex.getMessage(), request.getRequestURL().toString(), LocalDateTime.now(),
                new HashMap<>());
        return ResponseEntity.status(403).body(error);
    }

    @ExceptionHandler(AIServiceException.class)
    public ResponseEntity<?> handleAIService(AIServiceException ex, HttpServletRequest request) {
        ErrorModel error = new ErrorModel(502, ex.getMessage(), request.getRequestURL().toString(), LocalDateTime.now(),
                new HashMap<>());
        return ResponseEntity.status(502).body(error);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<?> handleNotFound(ResourceNotFoundException ex, HttpServletRequest request) {
        ErrorModel error = new ErrorModel(404, ex.getMessage(), request.getRequestURL().toString(), LocalDateTime.now(),
                new HashMap<>());
        return ResponseEntity.status(404).body(error);
    }

    // -----------------------------------------------------------------------
    // AI credit metering: mã lỗi ổn định nằm trong detail.code (mục 4 của M2a).
    // -----------------------------------------------------------------------

    /** Thiếu credit để giữ chỗ: 402, không gọi provider, không tạo reservation (AC-RESERVE-02). */
    @ExceptionHandler(AiCreditInsufficientException.class)
    public ResponseEntity<?> handleAiCreditInsufficient(AiCreditInsufficientException ex,
                                                        HttpServletRequest request) {
        Map<String, Object> details = aiErrorDetails(AiCreditInsufficientException.CODE,
                ex.getFeatureCode(), request);
        details.put("requiredMicro", ex.getRequiredMicro());
        details.put("availableMicro", ex.getAvailableMicro());
        return ResponseEntity.status(402).body(error(402, ex.getMessage(), request, details));
    }

    /** Chạm trần chi tiêu tháng: 429 + Retry-After tới đầu kỳ kế tiếp (AC-QUOTA-04). */
    @ExceptionHandler(AiCreditMonthlyCapExceededException.class)
    public ResponseEntity<?> handleAiMonthlyCap(AiCreditMonthlyCapExceededException ex,
                                                HttpServletRequest request) {
        LocalDateTime resetAt = YearMonth.now().plusMonths(1).atDay(1).atStartOfDay();
        long retryAfterSeconds = Math.max(60L, Duration.between(LocalDateTime.now(), resetAt).getSeconds());
        Map<String, Object> details = aiErrorDetails(AiCreditMonthlyCapExceededException.CODE,
                ex.getFeatureCode(), request);
        details.put("capMicro", ex.getCapMicro());
        details.put("usedPaidMicro", ex.getUsedPaidMicro());
        details.put("resetAt", resetAt.toString());
        details.put("retryAfterSeconds", retryAfterSeconds);
        return ResponseEntity.status(429)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds))
                .body(error(429, ex.getMessage(), request, details));
    }

    /** Vượt 20 request/phút/user/feature: 429 + Retry-After, không gọi AI (AC-RATE-01). */
    @ExceptionHandler(AiRateLimitExceededException.class)
    public ResponseEntity<?> handleAiRateLimit(AiRateLimitExceededException ex, HttpServletRequest request) {
        Map<String, Object> details = aiErrorDetails(AiRateLimitExceededException.CODE,
                ex.getFeatureCode(), request);
        details.put("limitPerMinute", ex.getLimitPerMinute());
        details.put("retryAfterSeconds", ex.getRetryAfterSeconds());
        return ResponseEntity.status(429)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()))
                .body(error(429, ex.getMessage(), request, details));
    }

    /** Feature tắt hoặc billing_mode=OFF: 503, không gọi AI (AC-FEATURE-CFG-03/SHADOW-06). */
    @ExceptionHandler(AiFeatureDisabledException.class)
    public ResponseEntity<?> handleAiFeatureDisabled(AiFeatureDisabledException ex,
                                                     HttpServletRequest request) {
        Map<String, Object> details = aiErrorDetails(ex.getCode(), ex.getFeatureCode(), request);
        details.put("reason", ex.getReason());
        return ResponseEntity.status(503).body(error(503, ex.getMessage(), request, details));
    }

    /** Thiếu dòng giá hiệu lực: 503, không gọi AI (AC-PRICING-05). */
    @ExceptionHandler(AiPriceNotConfiguredException.class)
    public ResponseEntity<?> handleAiPriceNotConfigured(AiPriceNotConfiguredException ex,
                                                        HttpServletRequest request) {
        Map<String, Object> details = aiErrorDetails(AiPriceNotConfiguredException.CODE, null, request);
        return ResponseEntity.status(503).body(error(503, ex.getMessage(), request, details));
    }

    /** Output sai schema sau khi đã hết attempt: 502 (matrix 3b). */
    @ExceptionHandler(AiInvalidOutputException.class)
    public ResponseEntity<?> handleAiInvalidOutput(AiInvalidOutputException ex, HttpServletRequest request) {
        Map<String, Object> details = aiErrorDetails(AiInvalidOutputException.CODE, null, request);
        details.put("validationErrors", ex.getErrors());
        return ResponseEntity.status(502).body(error(502, ex.getMessage(), request, details));
    }

    /** Provider lỗi/thiếu usage/sai schema sau mọi attempt: 502, đã hoàn 100% (AC-REFUND-01). */
    @ExceptionHandler(AiUpstreamException.class)
    public ResponseEntity<?> handleAiUpstream(AiUpstreamException ex, HttpServletRequest request) {
        Map<String, Object> details = aiErrorDetails(ex.getCode(), ex.getFeatureCode(), request);
        if (ex.getRequestId() != null) {
            details.put("requestId", ex.getRequestId());
        }
        details.put("attempts", ex.getAttempts());
        details.put("retryable", ex.isRetryable());
        if (ex.getProvider() != null) details.put("provider", ex.getProvider());
        if (ex.getModel() != null) details.put("model", ex.getModel());
        if (ex.getProviderStatus() != null) details.put("providerStatus", ex.getProviderStatus());
        if (ex.getProviderErrorCode() != null) details.put("providerErrorCode", ex.getProviderErrorCode());
        if (ex.getProviderErrorType() != null) details.put("providerErrorType", ex.getProviderErrorType());
        if (ex.getCauseCode() != null) {
            details.put("causeCode", ex.getCauseCode());
        }
        return ResponseEntity.status(502).body(error(502, ex.getMessage(), request, details));
    }

    /** Dữ liệu thô vượt giới hạn token của feature: 400, không reserve (AC-RESERVE-07). */
    @ExceptionHandler(AiInputTooLargeException.class)
    public ResponseEntity<?> handleAiInputTooLarge(AiInputTooLargeException ex,
                                                   HttpServletRequest request) {
        Map<String, Object> details = aiErrorDetails(AiInputTooLargeException.CODE,
                ex.getFeatureCode(), request);
        details.put("estimatedTokens", ex.getEstimatedTokens());
        details.put("maxInputTokens", ex.getMaxInputTokens());
        return ResponseEntity.status(400).body(error(400, ex.getMessage(), request, details));
    }

    private static Map<String, Object> aiErrorDetails(String code, String featureCode,
                                                      HttpServletRequest request) {
        Map<String, Object> details = new HashMap<>();
        details.put("code", code);
        if (featureCode != null) {
            details.put("featureCode", featureCode);
        }
        String requestId = requestId(request);
        if (requestId != null) {
            details.put("requestId", requestId);
        }
        return details;
    }

    private static String requestId(HttpServletRequest request) {
        Object attribute = request.getAttribute(RequestIdFilter.ATTRIBUTE);
        if (attribute instanceof String value) {
            return value;
        }
        return RequestIdFilter.currentRequestId();
    }

    private static ErrorModel error(int status, String message, HttpServletRequest request,
                                    Map<String, Object> details) {
        return new ErrorModel(status, message, request.getRequestURL().toString(), LocalDateTime.now(), details);
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<?> handleConflict(ConflictException ex, HttpServletRequest request) {
        ErrorModel error = new ErrorModel(409, ex.getMessage(), request.getRequestURL().toString(), LocalDateTime.now(),
                new HashMap<>());
        return ResponseEntity.status(409).body(error);
    }

    @ExceptionHandler(MailDeliveryException.class)
    public ResponseEntity<?> handleMailDelivery(MailDeliveryException ex, HttpServletRequest request) {
        ErrorModel error = new ErrorModel(502, ex.getMessage(), request.getRequestURL().toString(), LocalDateTime.now(),
                new HashMap<>());
        return ResponseEntity.status(502).body(error);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorModel> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean anonymous = authentication == null || authentication instanceof AnonymousAuthenticationToken;
        int status = anonymous ? 401 : 403;
        ErrorModel error = new ErrorModel(status, anonymous ? "Yêu cầu đăng nhập" : "Bạn không có quyền truy cập chức năng quản trị",
                request.getRequestURL().toString(), LocalDateTime.now(), new HashMap<>());
        return ResponseEntity.status(status).body(error);
    }

    /** Request body is missing or not valid JSON. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<?> handleUnreadableBody(HttpMessageNotReadableException ex, HttpServletRequest request) {
        ErrorModel error = new ErrorModel(400, "Dữ liệu gửi lên không đúng định dạng", request.getRequestURL().toString(),
                LocalDateTime.now(), new HashMap<>());
        return ResponseEntity.status(400).body(error);
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<?> handleOther(RuntimeException ex, HttpServletRequest request) {
        log.error("Unhandled error on {}", request.getRequestURL(), ex);
        ErrorModel error = new ErrorModel(500, "Lỗi hệ thống. Vui lòng thử lại sau.", request.getRequestURL().toString(), LocalDateTime.now(),
                new HashMap<>());
        return ResponseEntity.status(500).body(error);
    }

    @ExceptionHandler(AiRequestConflictException.class)
    public ResponseEntity<?> handleAiRequestConflict(AiRequestConflictException ex, HttpServletRequest request) {
        return ResponseEntity.status(ex.getStatus()).body(error(ex.getStatus(), ex.getMessage(), request,
                aiErrorDetails(ex.getCode(), null, request)));
    }

    @ExceptionHandler(UseCreditDeprecatedException.class)
    public ResponseEntity<?> handleUseCreditDeprecated(UseCreditDeprecatedException ex, HttpServletRequest request) {
        return ResponseEntity.status(400).body(error(400, ex.getMessage(), request,
                aiErrorDetails(UseCreditDeprecatedException.CODE, null, request)));
    }
}
