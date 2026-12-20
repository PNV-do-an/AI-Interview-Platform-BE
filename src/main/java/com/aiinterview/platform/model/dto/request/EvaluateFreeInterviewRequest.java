package com.aiinterview.platform.model.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;

public record EvaluateFreeInterviewRequest(
        @Size(max = 200, message = "Job title must not exceed 200 characters") String jobTitle,
        @Size(max = 6000, message = "Job description must not exceed 6000 characters") String jdText,
        @Size(max = 10, message = "Interview transcript must not exceed 10 turns")
        List<@Valid FreeInterviewTurn> transcript) {
}
