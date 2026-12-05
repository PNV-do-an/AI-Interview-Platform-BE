package com.aiinterview.platform.common.exception;

public class UseCreditDeprecatedException extends RuntimeException {
    public static final String CODE = "USE_CREDIT_DEPRECATED";

    public UseCreditDeprecatedException() {
        super("Credit usage is metered by AI requests; /use is deprecated.");
    }
}
