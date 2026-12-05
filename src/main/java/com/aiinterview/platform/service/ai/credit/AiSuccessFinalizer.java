package com.aiinterview.platform.service.ai.credit;

@FunctionalInterface
public interface AiSuccessFinalizer<T> {
    T finalizeSuccess(T value);
}
