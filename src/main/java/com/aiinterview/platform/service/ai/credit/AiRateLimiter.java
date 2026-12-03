package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.common.exception.AiRateLimitExceededException;
import com.aiinterview.platform.config.AiCreditProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rate limit in-memory theo {@code user + feature} dùng sliding window 60 giây.
 *
 * <p>Chỉ đúng khi triển khai một instance (giả định R-04). Không dùng Redis và
 * không thêm dependency: mỗi khoá giữ một {@link ArrayDeque} timestamp millis,
 * mỗi lần kiểm tra thì đẩy mốc thời gian cũ ra khỏi cửa sổ. Khoá không còn hoạt
 * động bị xoá khi cửa sổ rỗng để map không phình mãi.</p>
 */
@Component
@RequiredArgsConstructor
public class AiRateLimiter {

    static final long WINDOW_MILLIS = 60_000L;

    /** Thời gian client nên chờ trước khi thử lại (AC-RATE-01). */
    public static final int RETRY_AFTER_SECONDS = 30;

    private final AiCreditProperties properties;

    private final ConcurrentHashMap<String, Deque<Long>> windows = new ConcurrentHashMap<>();

    /**
     * Ghi nhận một request cho khoá; ném 429 khi vượt hạn mức.
     *
     * @param userId      null ⇒ dùng {@code "system"} cho job/batch không có user
     * @param featureCode mã feature
     */
    public void acquire(String userId, String featureCode) {
        String key = key(userId, featureCode);
        long now = System.currentTimeMillis();
        int limit = Math.max(1, properties.getRateLimitPerMinute());
        Deque<Long> window = windows.computeIfAbsent(key, k -> new ArrayDeque<>());

        // Đồng bộ trên chính deque: thao tác head/tail phải nguyên tử theo khoá.
        synchronized (window) {
            evictOlderThan(window, now);
            if (window.size() >= limit) {
                throw new AiRateLimitExceededException(featureCode, limit, RETRY_AFTER_SECONDS);
            }
            window.addLast(now);
        }
    }

    /** Xoá toàn bộ bộ đếm (dùng trong test). */
    public void clear() {
        windows.clear();
    }

    private static void evictOlderThan(Deque<Long> window, long now) {
        while (!window.isEmpty() && now - window.peekFirst() >= WINDOW_MILLIS) {
            window.pollFirst();
        }
    }

    private static String key(String userId, String featureCode) {
        String owner = userId == null || userId.isBlank() ? "system" : userId;
        return owner + '|' + featureCode;
    }

    /** Số khoá đang được theo dõi — dùng cho test/giám sát bộ nhớ. */
    public int trackedKeys() {
        return windows.size();
    }
}
