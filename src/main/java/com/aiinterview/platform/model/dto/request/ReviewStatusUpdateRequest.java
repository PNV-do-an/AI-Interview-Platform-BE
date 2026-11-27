package com.aiinterview.platform.model.dto.request;

import com.aiinterview.platform.model.enums.QuestionReviewStatus;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** Admin duyệt / từ chối một câu trong bộ (spec 2026-11-24 §7.7). */
@Data
public class ReviewStatusUpdateRequest {

    @NotNull(message = "reviewStatus không được để trống")
    private QuestionReviewStatus reviewStatus;
}
