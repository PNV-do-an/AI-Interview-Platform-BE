package com.aiinterview.platform.controller.job;

import com.aiinterview.platform.common.response.ApiResponse;
import com.aiinterview.platform.model.dto.response.MarketSnapshotResponse;
import com.aiinterview.platform.model.dto.response.PositionRecommendationResponse;
import com.aiinterview.platform.model.dto.response.PositionOptionsResponse;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.service.job.PositionOptionService;
import com.aiinterview.platform.service.job.PositionRecommendationService;
import com.aiinterview.platform.service.auth.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/positions")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class PositionController {

    private final PositionRecommendationService positionRecommendationService;
    private final PositionOptionService positionOptionService;
    private final UserService userService;

    /**
     * GET /api/v1/positions/options?q=&limit= — danh mục vị trí đang hoạt động + danh sách level hợp lệ
     * để STAFF chọn khi nhập JD (thay cho việc gõ tay tên vị trí).
     */
    @GetMapping("/options")
    public ResponseEntity<ApiResponse<PositionOptionsResponse>> getPositionOptions(
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(defaultValue = "20") int limit) {
        return ResponseEntity.ok(ApiResponse.success(positionOptionService.options(q, limit)));
    }

    /** GET /api/v1/positions/recommendations — xếp hạng vị trí theo độ phủ kỹ năng của CV
     * (phần trăm khớp trước, số kỹ năng khớp sau). */
    @GetMapping("/recommendations")
    public ResponseEntity<ApiResponse<List<PositionRecommendationResponse>>> getRecommendations(
            @RequestParam(defaultValue = "10") int limit,
            Authentication authentication) {
        User user = currentUser(authentication);
        int safeLimit = Math.max(1, Math.min(limit, 50));
        return ResponseEntity.ok(ApiResponse.success(
                positionRecommendationService.recommend(user.getId(), safeLimit)));
    }

    /** GET /api/v1/positions/{positionId}/match — chi tiet ky nang trung khop / con thieu cua mot vi tri */
    @GetMapping("/{positionId}/match")
    public ResponseEntity<ApiResponse<PositionRecommendationResponse>> matchPosition(
            @PathVariable Long positionId,
            Authentication authentication) {
        User user = currentUser(authentication);
        return ResponseEntity.ok(ApiResponse.success(
                positionRecommendationService.matchPosition(user.getId(), positionId)));
    }

    /**
     * GET /api/v1/positions/market — ảnh chụp nhu cầu kỹ năng của catalog đang hoạt động, kèm cờ
     * kỹ năng CV đã có. Không gọi AI; chỉ đếm vị trí trong danh mục.
     */
    @GetMapping("/market")
    public ResponseEntity<ApiResponse<MarketSnapshotResponse>> getMarketSnapshot(
            @RequestParam(defaultValue = "20") int limit,
            Authentication authentication) {
        User user = currentUser(authentication);
        int safeLimit = Math.max(1, Math.min(limit, 50));
        return ResponseEntity.ok(ApiResponse.success(
                positionRecommendationService.marketSnapshot(user.getId(), safeLimit)));
    }

    private User currentUser(Authentication authentication) {
        return userService.findByEmail(authentication.getName());
    }
}
