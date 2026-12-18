package com.aiinterview.platform.service.auth.impl;

import com.aiinterview.platform.common.exception.InvalidAccountException;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.entity.UserOauthLink;
import com.aiinterview.platform.model.enums.OauthProvider;
import com.aiinterview.platform.model.repository.UserOauthLinkRepository;
import com.aiinterview.platform.model.repository.UserRepository;
import com.aiinterview.platform.service.auth.OauthIdentity;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Phần dùng chung của đăng nhập Google/GitHub: tìm theo liên kết trước rồi mới theo email,
 * tự tạo tài khoản social (chưa có mật khẩu thật), chặn tài khoản đã xóa/khóa/đã hủy liên kết,
 * tự nối lại liên kết khi email khớp và tự mở khóa tạm khóa khi đăng nhập thành công.
 */
final class OauthLoginSupport {

    private OauthLoginSupport() {
    }

    static User resolveOrCreate(OauthIdentity identity,
                                UserRepository userRepository,
                                UserOauthLinkRepository linkRepository,
                                PasswordEncoder passwordEncoder) {
        OauthProvider provider = identity.provider();
        String providerUserId = identity.providerUserId() == null ? "" : identity.providerUserId().trim();
        String email = identity.email() == null ? "" : identity.email().trim();
        String username = identity.username() == null ? "" : identity.username().trim();

        UserOauthLink existingLink = null;
        User user = null;
        if (!providerUserId.isEmpty()) {
            existingLink = linkRepository
                    .findByProviderAndProviderUserId(provider, providerUserId)
                    .orElse(null);
            if (existingLink != null) {
                user = userRepository.findById(existingLink.getUserId()).orElse(null);
            }
        }
        if (user == null) {
            user = userRepository.findByEmail(email).orElse(null);
        }

        if (user == null) {
            String name = identity.name() == null ? "" : identity.name().trim();
            if (name.isEmpty()) {
                name = username.isEmpty() ? email.substring(0, email.indexOf('@')) : username;
            }
            user = userRepository.save(User.builder()
                    .email(email)
                    .fullName(name)
                    .password(passwordEncoder.encode(UUID.randomUUID().toString()))
                    .enabled(true)
                    .passwordSet(false)
                    .build());
        }

        if (user.getDeletedAt() != null) {
            throw new InvalidAccountException("Tài khoản không tồn tại hoặc đã bị xóa");
        }
        if (user.isLocked()) {
            throw new InvalidAccountException("Tài khoản của bạn đã bị khóa bởi quản trị viên. Vui lòng liên hệ hỗ trợ.");
        }
        if (provider == OauthProvider.GOOGLE && user.isGoogleUnlinked()) {
            throw new InvalidAccountException(
                    "Bạn đã hủy liên kết Google. Vui lòng đăng nhập bằng mật khẩu và kết nối lại trong Cài đặt tài khoản.");
        }
        if (provider == OauthProvider.GITHUB && user.isGithubUnlinked()) {
            throw new InvalidAccountException(
                    "Bạn đã hủy liên kết GitHub. Vui lòng đăng nhập bằng mật khẩu và kết nối lại trong Cài đặt tài khoản.");
        }

        if (user.getDeactivatedAt() != null) {
            user.setDeactivatedAt(null);
            userRepository.save(user);
        }

        // Đăng nhập bằng email khớp tài khoản đã tồn tại: tự ghi nhận liên kết để lần sau đi thẳng theo provider id.
        // Tài khoản đã có dòng liên kết cho provider này (provider id cũ) thì giữ nguyên, tránh vi phạm
        // unique (user_id, provider) — lần sau vẫn khớp theo email đã xác minh.
        if (!providerUserId.isEmpty() && existingLink == null
                && linkRepository.findByUserIdAndProvider(user.getId(), provider).isEmpty()) {
            linkRepository.save(UserOauthLink.builder()
                    .userId(user.getId())
                    .provider(provider)
                    .providerUserId(providerUserId)
                    .providerEmail(email.isEmpty() ? null : email)
                    .providerUsername(username.isEmpty() ? null : username)
                    .linkedAt(LocalDateTime.now())
                    .build());
        }

        return user;
    }
}
