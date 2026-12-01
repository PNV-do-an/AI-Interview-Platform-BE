package com.aiinterview.platform.service.job;

import com.aiinterview.platform.model.dto.response.MarketSnapshotResponse;
import com.aiinterview.platform.model.dto.response.PositionRecommendationResponse;

import java.util.List;

public interface PositionRecommendationService {

    /** Xếp hạng vị trí theo số kỹ năng trong CV trùng với kỹ năng yêu cầu của vị trí. */
    List<PositionRecommendationResponse> recommend(Long userId, int limit);

    /** Chi tiết độ khớp của một vị trí với CV hiện tại. */
    PositionRecommendationResponse matchPosition(Long userId, Long positionId);

    /**
     * Ảnh chụp nhu cầu kỹ năng của catalog đang hoạt động, kèm đánh dấu kỹ năng CV đã có / còn thiếu.
     *
     * @param limit số kỹ năng trả về (đã được controller chặn khoảng hợp lệ)
     */
    MarketSnapshotResponse marketSnapshot(Long userId, int limit);
}
