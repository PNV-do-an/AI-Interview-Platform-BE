package com.aiinterview.platform.model.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * Nhu cầu kỹ năng của thị trường kèm mức độ CV đã đáp ứng — trả lời câu "thị trường đang cần gì, mình
 * thiếu gì": xếp hạng kỹ năng theo số vị trí yêu cầu, đánh dấu kỹ năng user đã có và tổng hợp số kỹ năng
 * còn thiếu để định hướng học thêm hoặc chọn vị trí đích.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MarketSnapshotResponse {

    /** Số vị trí active có khai ít nhất một kỹ năng (mẫu số của {@code demandPercentage}). */
    private int positionCount;

    /** Số kỹ năng khác nhau (theo khóa chuẩn hóa) mà catalog yêu cầu. */
    private int demandedSkillCount;

    /** Số khóa kỹ năng đọc được từ CV mới nhất; 0 khi user chưa có CV. */
    private int cvSkillCount;

    /** Số kỹ năng catalog yêu cầu mà CV đã có. */
    private int coveredSkillCount;

    /** Số kỹ năng catalog yêu cầu mà CV còn thiếu (khoảng trống thị trường của user). */
    private int missingSkillCount;

    /** Danh sách nhu cầu, sắp theo số vị trí yêu cầu giảm dần rồi tên; cắt theo tham số limit. */
    @Builder.Default
    private List<SkillDemand> skills = new ArrayList<>();

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SkillDemand {

        private String skillKey;
        private String skillName;

        /** Số vị trí active yêu cầu kỹ năng này (mỗi vị trí đếm một lần kể cả khai trùng tên). */
        private int positionCount;

        /** {@code positionCount} / {@code positionCount} của ảnh chụp, làm tròn phần trăm. */
        private int demandPercentage;

        /** CV mới nhất đã có kỹ năng này chưa (tính cả kỹ năng chung suy ra được từ kỹ năng cụ thể). */
        private boolean coveredByCv;
    }
}
