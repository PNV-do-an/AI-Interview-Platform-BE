package com.aiinterview.platform.service.job;

import com.aiinterview.platform.model.dto.response.JdRecommendationResponse;

import java.util.List;

/**
 * Xếp hạng JD đang mở theo độ khớp với CV của ứng viên.
 *
 * <p>Khác luồng cũ so vị trí seed, service này so thẳng từng JD thật: bộ kỹ năng do STAFF nhập
 * ({@link JdSkillSetService}), chấm điểm theo trọng số NEED HAVE 3 / GOOD TO HAVE 1, và tự tách phần
 * NEED HAVE "chung" của nhóm vị trí ngay lúc đọc. Không lọc JD theo NEED HAVE hay theo level — JD
 * thiếu yêu cầu vẫn hiện kèm cờ cảnh báo, chỉ tụt hạng.</p>
 */
public interface JdMatchService {

    /**
     * Danh sách JD gợi ý cho ứng viên, đã sắp xếp tất định và cắt theo {@code limit}.
     *
     * @param userId ứng viên cần gợi ý
     * @param limit  số dòng tối đa; chặn về khoảng 1..50
     * @param group  true để mỗi khoá {@code goodToHaveKey@positionKey} chỉ giữ JD đứng đầu
     * @throws com.aiinterview.platform.common.exception.BadRequestException CV chưa có kỹ năng
     */
    List<JdRecommendationResponse> recommend(Long userId, int limit, boolean group);

    /**
     * Chi tiết độ khớp của một JD đang mở; phần CHUNG được tính trên cùng nhóm JD như khi lấy danh
     * sách nên hai endpoint luôn nhất quán.
     *
     * @throws com.aiinterview.platform.common.exception.ResourceNotFoundException JD không tồn tại,
     *                                                                           không {@code OPEN} hoặc đã xoá mềm
     */
    JdRecommendationResponse match(Long userId, Long jobId);
}
