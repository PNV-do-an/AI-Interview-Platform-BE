package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.model.dto.request.PrepareInterviewRequest;
import com.aiinterview.platform.model.dto.response.InterviewSeedPlanResponse;

/**
 * Chương trình phỏng vấn: từ JD (hoặc vị trí user mong muốn) suy ra kỹ năng, gom câu nền từ
 * bank và cắt theo quota archetype của phong cách — không gọi AI nếu cell đã có bộ.
 */
public interface InterviewSeedService {

    /**
     * Chuẩn bị câu nền cho một buổi phỏng vấn theo JD.
     *
     * <p>Skill lấy từ {@code job.requiredSkills}; JD chưa khai thì match {@code job.position} với
     * {@code position_catalog}. User không chọn skill — chỉ chọn JD, số câu, ngôn ngữ và style.</p>
     *
     * @throws com.aiinterview.platform.common.exception.BadRequestException khi JD không suy ra
     *         được skill nào, hoặc không có câu hỏi nào dùng được
     */
    InterviewSeedPlanResponse prepare(Long userId, PrepareInterviewRequest request);
}
