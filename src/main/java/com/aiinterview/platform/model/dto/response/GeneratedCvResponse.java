package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.dto.request.CvBuilderData;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GeneratedCvResponse {

    private Long id;
    private String templateId;
    private String title;
    private String content;
    /** Dữ liệu form builder; null với CV tạo bằng AI. */
    private CvBuilderData data;
    private Long jobId;
    private String jobTitle;
    private String companyName;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}