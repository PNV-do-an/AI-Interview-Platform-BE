package com.aiinterview.platform.model.dto.request;

import jakarta.validation.constraints.Size;

public record FreeInterviewTurn(
        @Size(max = 500, message = "Question text must not exceed 500 characters") String questionText,
        @Size(max = 1500, message = "Answer text must not exceed 1500 characters") String answerText) {
}
