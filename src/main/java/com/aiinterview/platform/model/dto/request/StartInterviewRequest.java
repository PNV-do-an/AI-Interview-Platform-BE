package com.aiinterview.platform.model.dto.request;

import com.aiinterview.platform.model.enums.InterviewMode;
import com.aiinterview.platform.model.enums.InterviewStyle;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class StartInterviewRequest {

    @NotNull(message = "Chế độ luyện tập không được để trống")
    private InterviewMode mode;

    /** Job id — required when mode = MOCK */
    private Long jobId;

    /** Topic — required when mode = KNOWLEDGE */
    private String topic;

    /**
     * Số câu mong muốn; 0 = dùng mặc định admin (GET /api/v1/mock-interviews/config).
     */
    @Min(value = 0, message = "Số câu hỏi không được âm")
    @Max(value = 20, message = "Số câu hỏi tối đa là 20")
    private int questionCount = 0;

    /**
     * Chỉ dùng cho {@code mode = AVATAR}: có style thì BE lấy bộ câu nền từ bank theo JD +
     * style (đồng thời là số câu mong muốn); bỏ trống thì giữ đường cũ — AI service tự sinh câu.
     */
    private InterviewStyle style;
}
