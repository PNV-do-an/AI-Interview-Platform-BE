package com.aiinterview.platform.model.entity;

import com.aiinterview.platform.model.enums.OauthProvider;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Một liên kết giữa tài khoản nền tảng và tài khoản Google/GitHub.
 * Không khai báo khóa ngoại JPA tới User để tránh ràng buộc khi xóa hàng loạt.
 */
@Entity
@Table(name = "user_oauth_links")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserOauthLink {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OauthProvider provider;

    @Column(name = "provider_user_id", nullable = false)
    private String providerUserId;

    @Column(name = "provider_email")
    private String providerEmail;

    @Column(name = "provider_username")
    private String providerUsername;

    @Column(name = "linked_at", nullable = false)
    private LocalDateTime linkedAt;
}
