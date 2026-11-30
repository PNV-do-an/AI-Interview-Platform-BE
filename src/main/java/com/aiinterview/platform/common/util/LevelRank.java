package com.aiinterview.platform.common.util;

import java.util.Locale;
import java.util.Map;

/**
 * Quy đổi nhãn cấp bậc ({@code position_catalog.level}, {@code user_cv.target_level}) thành thứ hạng
 * số để so sánh.
 *
 * <p>Dữ liệu hiện dùng cả hai cách viết — catalog seed ghi {@code MID} còn hồ sơ người dùng ghi
 * {@code MIDDLE} — nên mọi biến thể phải về cùng một hạng. Nhãn lạ trả về {@code null} để nơi gọi
 * bỏ qua so sánh thay vì đoán bừa.</p>
 */
public final class LevelRank {

    private static final Map<String, Integer> RANKS = Map.of(
            "intern", 0,
            "fresher", 1,
            "junior", 1,
            "mid", 2,
            "middle", 2,
            "senior", 3,
            "lead", 4,
            "principal", 5);

    private LevelRank() {
    }

    /** Thứ hạng của nhãn cấp bậc; {@code null} khi nhãn rỗng hoặc không nhận diện được. */
    public static Integer rank(String level) {
        if (level == null || level.isBlank()) {
            return null;
        }
        return RANKS.get(level.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Số bậc vị trí cao hơn cấp bậc mục tiêu của người dùng: dương = cần lên level, 0 = đúng tầm,
     * âm = vị trí thấp hơn mục tiêu. {@code null} khi một trong hai nhãn không đọc được — cảnh báo
     * chỉ được dựa trên dữ liệu chắc chắn.
     */
    public static Integer gap(String positionLevel, String targetLevel) {
        Integer position = rank(positionLevel);
        Integer target = rank(targetLevel);
        if (position == null || target == null) {
            return null;
        }
        return position - target;
    }
}
