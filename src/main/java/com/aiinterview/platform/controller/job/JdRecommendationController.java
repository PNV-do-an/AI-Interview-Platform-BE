package com.aiinterview.platform.controller.job;

import com.aiinterview.platform.common.response.ApiResponse;
import com.aiinterview.platform.model.dto.response.JdRecommendationResponse;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.service.auth.UserService;
import com.aiinterview.platform.service.job.JdMatchService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Gợi ý JD đang mở theo độ khớp với CV — thay luồng so vị trí seed
 * ({@code /api/v1/positions/recommendations} vẫn giữ nhưng đã deprecated).
 */
@RestController
@RequestMapping("/api/v1/jd-recommendations")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class JdRecommendationController {

    private final JdMatchService jdMatchService;
    private final UserService userService;

    /**
     * GET /api/v1/jd-recommendations?limit=&group= — danh sách JD xếp theo độ khớp có trọng số.
     * {@code limit} mặc định 10 và bị chặn về 1..50 ở tầng service; {@code group=true} giữ một JD
     * cho mỗi định danh {@code goodToHaveKey@positionKey}. Ứng viên chưa scan CV nhận 400.
     */
    @GetMapping
    public ResponseEntity<ApiResponse<List<JdRecommendationResponse>>> getRecommendations(
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "false") boolean group,
            Authentication authentication) {
        User user = currentUser(authentication);
        return ResponseEntity.ok(ApiResponse.success(
                jdMatchService.recommend(user.getId(), limit, group)));
    }

    /** GET /api/v1/jd-recommendations/{jobId} — chi tiết độ khớp của một JD đang công khai. */
    @GetMapping("/{jobId}")
    public ResponseEntity<ApiResponse<JdRecommendationResponse>> getRecommendation(
            @PathVariable Long jobId,
            Authentication authentication) {
        User user = currentUser(authentication);
        return ResponseEntity.ok(ApiResponse.success(jdMatchService.match(user.getId(), jobId)));
    }

    private User currentUser(Authentication authentication) {
        return userService.findByEmail(authentication.getName());
    }
}
