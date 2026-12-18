package com.aiinterview.platform.model.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** Tùy chọn nhận thông báo & hiển thị hồ sơ của một tài khoản. */
@Entity
@Table(name = "user_notification_preferences")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserNotificationPreference {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "ai_match", nullable = false)
    @Builder.Default
    private boolean aiMatch = true;

    @Column(nullable = false)
    @Builder.Default
    private boolean newsletter = false;

    @Column(name = "recruiter_visible", nullable = false)
    @Builder.Default
    private boolean recruiterVisible = true;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
