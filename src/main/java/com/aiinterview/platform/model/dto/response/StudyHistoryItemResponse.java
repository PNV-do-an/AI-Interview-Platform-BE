package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.enums.ProgramStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** Một dòng của {@code GET /api/v1/study/history} — mỗi program một dòng (spec §13.3). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudyHistoryItemResponse {

    private Long id;

    private String title;

    private ProgramStatus status;

    private Integer skillCount;

    private Integer totalQuestions;

    private Integer answered;

    private Double avgScore;

    private LocalDateTime createdAt;

    private LocalDateTime completedAt;
}
