package com.aiinterview.platform.model.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Hai bộ kỹ năng của một JD: NEED HAVE (bắt buộc) và GOOD TO HAVE (có thể có), do STAFF nhập.
 * Mỗi JD tối đa một dòng; phần NEED HAVE "chung" giữa các JD cùng vị trí không lưu ở đây mà được
 * tính lại lúc đọc.
 */
@Entity
@Table(name = "jd_skill_set")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JdSkillSet {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "jd_id", nullable = false, unique = true)
    private Long jobId;

    /** JSON array [{"key","name"}] của bộ NEED HAVE. */
    @Column(name = "need_have", nullable = false, columnDefinition = "TEXT")
    private String needHave;

    /** JSON array như trên của bộ GOOD TO HAVE; rỗng có nghĩa JD không có yêu cầu đặc biệt. */
    @Column(name = "good_to_have", columnDefinition = "TEXT")
    private String goodToHave;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void touch() {
        updatedAt = LocalDateTime.now();
    }
}
