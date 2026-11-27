package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.enums.SubtopicSource;
import com.aiinterview.platform.model.enums.SubtopicStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Bảng coverage của một skill (spec 2026-11-24 §7.9): mỗi subtopic ACTIVE một dòng kèm số bộ,
 * số câu và trạng thái để admin biết chỗ nào còn trống.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SubtopicCoverageResponse {

    private String skillKey;

    private List<Row> subtopics;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Row {

        private Long subtopicId;
        private String subtopicKey;
        private String subtopicName;
        private SubtopicSource source;
        private SubtopicStatus status;
        private long setCount;
        private long questionCount;
        /** OK = đã có bộ; MISSING = chưa có bộ nào; REVIEW = nhãn AI cần admin xem lại. */
        private String state;
        private String message;
    }
}
