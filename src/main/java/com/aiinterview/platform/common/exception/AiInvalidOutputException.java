package com.aiinterview.platform.common.exception;

import java.util.List;

/**
 * Kết quả AI không dùng được: rỗng, sai schema, bị cắt hoặc thiếu trường bắt buộc.
 *
 * <p>Đây là ngoại lệ duy nhất mà {@code AiFeatureHandler.parse} được phép ném để
 * báo "output không hợp lệ". Thông điệp phải <b>cụ thể</b> (ví dụ
 * {@code field `questions` thiếu 2 phần tử}) vì khung sẽ dùng chính thông điệp
 * này làm phản hồi cho lần thử tiếp theo (AC-METERING-06).</p>
 */
public class AiInvalidOutputException extends RuntimeException {

    public static final String CODE = "AI_INVALID_OUTPUT";

    private final List<String> errors;

    public AiInvalidOutputException(String message) {
        this(message, List.of());
    }

    public AiInvalidOutputException(String message, List<String> errors) {
        super(message);
        this.errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public List<String> getErrors() {
        return errors;
    }
}
