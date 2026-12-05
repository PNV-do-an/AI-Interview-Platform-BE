package com.aiinterview.platform.common.exception;

import lombok.Getter;

@Getter
public class AiRequestConflictException extends RuntimeException {
    private final String code;
    private final int status;

    public AiRequestConflictException(String code, int status, String message) {
        super(message);
        this.code = code;
        this.status = status;
    }
}
