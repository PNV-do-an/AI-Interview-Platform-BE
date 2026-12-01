package com.aiinterview.platform.model.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Kết quả sàng lọc chính sách của một JD vừa được STAFF tạo/sửa qua API.
 *
 * <p>JD do STAFF nhập được đăng ngay (không qua vòng duyệt), nên hệ thống vẫn chấm bằng rule của
 * {@code JdPolicyScreener} và trả lại đây để STAFF biết mình đã bị kiểm những gì. Trả kèm từng
 * check — không chỉ một con số — là để STAFF tự sửa tin thay vì đoán.</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JdScreeningReport {

    /** Điểm an toàn 0–100, mỗi check không đạt trừ 25 điểm; cũng là giá trị lưu vào {@code aiSafetyScore}. */
    private int safetyScore;

    /** True khi điểm đạt ngưỡng 60 hoặc toàn bộ check đều đạt. */
    private boolean passed;

    /** Danh sách check theo thứ tự cố định: tiêu đề, mô tả, yêu cầu, lộ thông tin liên hệ. */
    private List<Check> checks;

    /** Một check sàng lọc: khóa kỹ thuật, nhãn hiển thị và lý do đạt/không đạt bằng tiếng Việt. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Check {

        private String key;

        private String label;

        private boolean passed;

        private String note;
    }
}
