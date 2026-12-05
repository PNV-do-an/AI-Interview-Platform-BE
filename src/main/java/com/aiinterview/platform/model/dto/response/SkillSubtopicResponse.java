package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.enums.SubtopicSource;
import com.aiinterview.platform.model.enums.SubtopicStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Một subtopic của skill sau khi admin sửa (spec 2026-11-24 §7.9). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SkillSubtopicResponse {

    private Long id;
    private String skillKey;
    private String subtopicKey;
    private String subtopicName;
    private SubtopicSource source;
    private SubtopicStatus status;
    private Integer sortOrder;
}
