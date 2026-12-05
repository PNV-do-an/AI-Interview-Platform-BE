package com.aiinterview.platform.model.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** Gộp subtopic nguồn vào subtopic đích cùng skill (spec 2026-11-24 §7.9). */
@Data
public class SubtopicMergeRequest {

    @NotNull(message = "targetId không được để trống")
    private Long targetId;
}
