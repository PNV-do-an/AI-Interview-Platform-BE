package com.aiinterview.platform.model.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * Độ khớp giữa CV của ứng viên và một JD đang mở.
 *
 * <p>NEED HAVE được tách thành hai phần ngay lúc đọc: {@link Buckets#getNeedHaveCommon()} là kỹ năng
 * có mặt ở 100% JD cùng nhóm vị trí (chỉ để hiển thị, không lưu DB), phần còn lại là yêu cầu riêng
 * của JD. {@code score} là <b>độ khớp yêu cầu</b> theo trọng số NEED HAVE/GOOD TO HAVE, không phải
 * điểm năng lực của ứng viên.</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JdRecommendationResponse {

    private Long jobId;

    private String title;

    private String companyName;

    /** Vị trí dạng chuỗi hiển thị của JD ({@code job_descriptions.position}), có thể null với JD cũ. */
    private String position;

    /** Khóa vị trí dùng để gom nhóm: slug của {@code position_catalog} đã chuẩn hóa, hoặc {@code "_"}. */
    private String positionKey;

    /** Nhãn cấp bậc của JD ({@code experienceLevel}); null khi JD không khai báo. */
    private String level;

    /** Cấp bậc mục tiêu trong CV của ứng viên ({@code UserCv.targetLevel}); null khi CV chưa khai. */
    private String targetLevel;

    /**
     * Số bậc JD cao hơn cấp bậc mục tiêu trong CV: dương = JD yêu cầu cao hơn, 0 = đúng tầm, âm =
     * thấp hơn; null khi một trong hai nhãn không đọc được.
     */
    private Integer levelGap;

    /**
     * Điểm khớp theo trọng số NEED HAVE 3 / GOOD TO HAVE 1, làm tròn 1 chữ số thập phân; null khi JD
     * không có NEED HAVE (dữ liệu cũ chưa được STAFF bổ sung bộ kỹ năng) — khi đó JD xếp cuối.
     */
    private Double score;

    /** True khi CV đáp ứng đủ NEED HAVE — JD thiếu yêu cầu vẫn được gợi ý, chỉ tụt hạng. */
    private boolean meetsAllNeedHave;

    /** Định danh bộ GOOD TO HAVE đã sắp xếp, nối bằng {@code |}; {@code "NOTHING"} khi JD không có yêu cầu đặc biệt. */
    private String goodToHaveKey;

    /**
     * Khóa gộp khi {@code group=true}: {@code goodToHaveKey + "@" + positionKey}. Luôn trả kể cả khi
     * request không bật {@code group} để FE tự gộp mà không phải gọi lại.
     */
    private String groupId;

    /** Số kỹ năng NEED HAVE của JD — một nửa của tiêu chí phụ khi hai JD bằng điểm. */
    private int needHaveCount;

    /** Số kỹ năng GOOD TO HAVE của JD — nửa còn lại của tiêu chí phụ khi hai JD bằng điểm. */
    private int goodToHaveCount;

    /** Ba nhóm kỹ năng để FE hiển thị chi tiết vì sao JD khớp/không khớp. */
    private Buckets buckets;

    /** Ba rổ kỹ năng: NEED HAVE chung, NEED HAVE riêng và GOOD TO HAVE. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Buckets {

        /** NEED HAVE có ở 100% JD cùng nhóm — phần dùng chung, không phải yêu cầu riêng của JD. */
        private SkillBucket needHaveCommon;

        /** NEED HAVE chỉ của JD này (đã trừ phần chung). */
        private SkillBucket needHaveSpecific;

        /** GOOD TO HAVE — có thì tốt, thiếu không bị coi là không đạt yêu cầu. */
        private SkillBucket goodToHave;
    }

    /** Một rổ kỹ năng: cái CV đã có và cái còn thiếu, kèm hai con số để FE hiển thị nhanh. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SkillBucket {

        /** Tên hiển thị các kỹ năng CV đã có. */
        @Builder.Default
        private List<String> matched = new ArrayList<>();

        /** Tên hiển thị các kỹ năng CV còn thiếu (với GOOD TO HAVE chỉ là gợi ý, không phải điều kiện). */
        @Builder.Default
        private List<String> missing = new ArrayList<>();

        /** {@code matched.size()} — tách sẵn để FE không phải tự đếm. */
        private int matchedCount;

        /** Tổng số kỹ năng của rổ = {@code matched + missing}. */
        private int totalCount;

        /** Dựng rổ từ hai danh sách đã phân loại, giữ nguyên thứ tự STAFF nhập. */
        public static SkillBucket of(List<String> matched, List<String> missing) {
            List<String> matchedNames = matched == null ? List.of() : List.copyOf(matched);
            List<String> missingNames = missing == null ? List.of() : List.copyOf(missing);
            return SkillBucket.builder()
                    .matched(new ArrayList<>(matchedNames))
                    .missing(new ArrayList<>(missingNames))
                    .matchedCount(matchedNames.size())
                    .totalCount(matchedNames.size() + missingNames.size())
                    .build();
        }
    }
}
