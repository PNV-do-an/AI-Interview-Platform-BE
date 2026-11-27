package com.aiinterview.platform.common.exception;

/**
 * Xung đột dữ liệu nghiệp vụ (HTTP 409): ví dụ admin thêm câu trùng content_key trong cell
 * (spec 2026-11-24 §7.4). Khác {@code BadRequestException} (400): dữ liệu gửi lên đúng định
 * dạng nhưng va chạm với trạng thái hiện có.
 */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
