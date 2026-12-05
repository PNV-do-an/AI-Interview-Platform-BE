package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.enums.SubtopicSource;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Subtopic của một kỹ năng để user chọn khi tự tạo bộ câu hỏi.
 *
 * <p>Subtopic thuộc **skill**, không thuộc độ khó: cùng một subtopic có thể có bộ cho nhiều
 * độ khó khác nhau. {@code setCount} đếm trên toàn bộ độ khó.</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudySubtopicResponse {

    private Long id;

    private String subtopicKey;

    private String subtopicName;

    /** ADMIN = admin khai báo; AI_SUGGESTED = AI tự đặt ở lần sinh trước. */
    private SubtopicSource source;

    private long setCount;
}