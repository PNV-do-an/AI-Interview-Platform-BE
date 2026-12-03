package com.aiinterview.platform.model.dto.request;

import com.aiinterview.platform.model.enums.InterviewStyle;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * Yêu cầu gom câu nền cho một buổi phỏng vấn theo JD.
 *
 * <p>User chỉ chọn JD (không chọn skill): skill lấy từ {@code requiredSkills} của JD, thiếu thì
 * match vị trí JD với {@code position_catalog}. {@code style} chỉ đổi tỉ lệ archetype, không đổi cell.</p>
 */
@Data
public class PrepareInterviewRequest {

    @NotNull(message = "Vui lòng chọn tin tuyển dụng để luyện phỏng vấn")
    private Long jobId;

    @Min(value = 3, message = "Số câu hỏi tối thiểu là 3")
    @Max(value = 10, message = "Số câu hỏi tối đa là 10")
    private int questionCount = 5;

    /** Null/rỗng thì lấy {@code interview.question-language} trong cấu hình. */
    private String language;

    /** Null thì mặc định BALANCED. */
    private InterviewStyle style;
}
