package com.aiinterview.platform.model.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Một dòng cảnh báo trùng chéo: cùng {@code content_key} nằm ở nhiều bộ trong cùng skill
 * (spec 2026-11-24 §7.7). Chỉ đọc, không ghi cờ nào lên câu.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QuestionDuplicateResponse {

    private String skillKey;
    private String contentKey;
    private Long setCount;
    private Long questionCount;
}
