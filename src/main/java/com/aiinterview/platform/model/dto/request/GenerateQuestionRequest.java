package com.aiinterview.platform.model.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;

public record GenerateQuestionRequest(
        @Size(max = 200, message = "Job title must not exceed 200 characters") String jobTitle,
        @Size(max = 6000, message = "Job description must not exceed 6000 characters") String jdText,
        @Size(max = 10000, message = "CV text must not exceed 10000 characters") String cvText,
        @Size(max = 6, message = "Interview history must not exceed 6 turns")
        List<@Valid FreeInterviewTurn> history) {
}
