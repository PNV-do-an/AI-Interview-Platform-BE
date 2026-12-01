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
 * <p>NEED HAVE được tách thành hai phần ngay lúc đọc: {@code commonNeedHave} là kỹ năng có mặt ở
 * 100% JD cùng nhóm vị trí (chỉ để hiển thị, không lưu DB), phần còn lại là yêu cầu riêng của JD.
 * {@code score} là <b>độ khớp yêu cầu</b> theo trọng số NEED HAVE/GOOD TO HAVE, không phải điểm
 * năng lực của ứng viên.</p>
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

    /** Khóa vị trí dùng để gom nhóm CHUNG: slug của {@code position_catalog}, hoặc chuỗi vị trí đã chuẩn hóa, hoặc {@code "_"}. */
    private String positionKey;

    /** Nhãn cấp bậc của JD ({@code experienceLevel}); null khi JD không khai báo. */
    private String level;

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

    /** Tên hiển thị các kỹ năng NEED HAVE mà CV đã có. */
    @Builder.Default
    private List<String> matchedNeedHave = new ArrayList<>();

    /** Tên hiển thị các kỹ năng NEED HAVE mà CV còn thiếu. */
    @Builder.Default
    private List<String> missingNeedHave = new ArrayList<>();

    /** Tên hiển thị các kỹ năng NEED HAVE nằm trong phần CHUNG của nhóm vị trí. */
    @Builder.Default
    private List<String> commonNeedHave = new ArrayList<>();

    /** Tên hiển thị các kỹ năng GOOD TO HAVE mà CV đã có. */
    @Builder.Default
    private List<String> matchedGoodToHave = new ArrayList<>();

    /** True khi CV đáp ứng đủ NEED HAVE — JD thiếu yêu cầu vẫn được gợi ý, chỉ tụt hạng. */
    private boolean meetsAllNeedHave;

    /** Định danh bộ GOOD TO HAVE đã sắp xếp, nối bằng {@code |}; {@code "NOTHING"} khi JD không có yêu cầu đặc biệt. */
    private String goodToHaveKey;

    /** Tổng số yêu cầu của JD (NEED HAVE + GOOD TO HAVE), dùng làm tiêu chí phụ khi bằng điểm. */
    private int requirementCount;
}
