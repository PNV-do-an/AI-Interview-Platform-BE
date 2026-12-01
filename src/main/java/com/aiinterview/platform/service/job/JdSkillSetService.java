package com.aiinterview.platform.service.job;

import com.aiinterview.platform.model.dto.JdSkillRef;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Hai bộ kỹ năng của JD do STAFF nhập: NEED HAVE (bắt buộc) và GOOD TO HAVE (có thể có).
 * Phần NEED HAVE "chung" giữa các JD cùng vị trí không thuộc trách nhiệm của service này — nó được
 * tính lúc đọc để luôn khớp với danh sách JD đang mở.
 */
public interface JdSkillSetService {

    /**
     * Ghi đè bộ kỹ năng của một JD: chuẩn hóa khóa, bỏ trùng, kỹ năng nằm ở cả hai bộ thì chỉ giữ ở
     * GOOD TO HAVE, và NEED HAVE phải còn ít nhất một kỹ năng.
     *
     * @param jobId        JD đã tồn tại
     * @param needHave     tên kỹ năng bắt buộc như STAFF nhập
     * @param goodToHave   tên kỹ năng "có thể có" như STAFF nhập
     */
    View save(Long jobId, List<String> needHave, List<String> goodToHave);

    /** Bộ kỹ năng của một JD; JD chưa được nhập bộ kỹ năng thì suy ra từ {@code requiredSkills} cũ. */
    View resolve(Long jobId);

    /** Như {@link #resolve(Long)} nhưng nạp một lượt cho danh sách JD (tránh N+1). */
    Map<Long, View> resolveAll(Collection<Long> jobIds);

    /**
     * Bộ kỹ năng đã chuẩn hóa.
     *
     * @param jobId     JD tương ứng
     * @param needHave  NEED HAVE
     * @param goodToHave GOOD TO HAVE, rỗng nghĩa là JD không có yêu cầu đặc biệt
     * @param fallback  true khi dữ liệu lấy từ {@code requiredSkills} của JD cũ, chưa phải bộ do STAFF nhập
     */
    record View(Long jobId, List<JdSkillRef> needHave, List<JdSkillRef> goodToHave, boolean fallback) {
    }
}
