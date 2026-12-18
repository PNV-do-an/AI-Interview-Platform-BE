package com.aiinterview.platform.service.auth.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ConflictException;
import com.aiinterview.platform.common.exception.InvalidAccountException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.model.dto.request.DeleteAccountRequest;
import com.aiinterview.platform.model.dto.request.NotificationPreferencesRequest;
import com.aiinterview.platform.model.dto.request.PasswordConfirmRequest;
import com.aiinterview.platform.model.dto.response.NotificationPreferencesResponse;
import com.aiinterview.platform.model.dto.response.OauthLinkResponse;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.entity.UserNotificationPreference;
import com.aiinterview.platform.model.entity.UserOauthLink;
import com.aiinterview.platform.model.enums.OauthProvider;
import com.aiinterview.platform.model.repository.UserNotificationPreferenceRepository;
import com.aiinterview.platform.model.repository.UserOauthLinkRepository;
import com.aiinterview.platform.model.repository.UserRepository;
import com.aiinterview.platform.service.auth.AccountSelfService;
import com.aiinterview.platform.service.auth.GithubAuthInterface;
import com.aiinterview.platform.service.auth.GoogleAuthInterface;
import com.aiinterview.platform.service.auth.OauthIdentity;
import com.aiinterview.platform.service.auth.UserSessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class AccountSelfServiceImpl implements AccountSelfService {

    private final UserRepository userRepository;
    private final UserOauthLinkRepository userOauthLinkRepository;
    private final UserNotificationPreferenceRepository notificationPreferenceRepository;
    private final GoogleAuthInterface googleAuthInterface;
    private final GithubAuthInterface githubAuthInterface;
    private final PasswordEncoder passwordEncoder;
    private final UserSessionService userSessionService;

    @Override
    @Transactional(readOnly = true)
    public List<OauthLinkResponse> getOauthLinks(String email) {
        User user = requireUser(email);
        return List.of(OauthProvider.GOOGLE, OauthProvider.GITHUB).stream()
                .map(provider -> toResponse(provider,
                        userOauthLinkRepository.findByUserIdAndProvider(user.getId(), provider).orElse(null)))
                .toList();
    }

    @Override
    @Transactional
    public OauthLinkResponse linkGoogle(String email, String idToken) {
        User user = requireUser(email);
        OauthIdentity identity;
        try {
            identity = googleAuthInterface.verifyGoogleIdentity(idToken);
        } catch (InvalidAccountException e) {
            // Xác minh token khi đang đăng nhập: trả 400 để FE hiện lỗi tại modal liên kết,
            // không trả 401 (interceptor FE sẽ gọi refresh token / điều hướng nhầm).
            throw new BadRequestException(e.getMessage());
        }
        return linkIdentity(user, identity);
    }

    @Override
    @Transactional
    public OauthLinkResponse linkGithub(String email, String code, String redirectUri) {
        User user = requireUser(email);
        OauthIdentity identity;
        try {
            identity = githubAuthInterface.verifyGithubIdentity(code, redirectUri);
        } catch (InvalidAccountException e) {
            throw new BadRequestException(e.getMessage());
        }
        return linkIdentity(user, identity);
    }

    @Override
    @Transactional
    public void unlink(String email, OauthProvider provider) {
        User user = requireUser(email);
        UserOauthLink link = userOauthLinkRepository.findByUserIdAndProvider(user.getId(), provider)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Tài khoản chưa liên kết với " + providerLabel(provider)));
        if (!user.isPasswordSet()) {
            boolean hasOtherProvider = userOauthLinkRepository.findByUserIdOrderByLinkedAtAsc(user.getId())
                    .stream()
                    .anyMatch(row -> row.getProvider() != provider);
            if (!hasOtherProvider) {
                throw new BadRequestException(
                        "Không thể hủy liên kết cuối cùng khi tài khoản chưa có mật khẩu. "
                                + "Hãy đặt mật khẩu trước khi hủy liên kết.");
            }
        }
        userOauthLinkRepository.delete(link);
        if (provider == OauthProvider.GOOGLE) {
            user.setGoogleUnlinked(true);
        } else {
            user.setGithubUnlinked(true);
        }
        userRepository.save(user);
    }

    @Override
    @Transactional(readOnly = true)
    public NotificationPreferencesResponse getNotificationPreferences(String email) {
        User user = requireUser(email);
        return notificationPreferenceRepository.findById(user.getId())
                .map(AccountSelfServiceImpl::toResponse)
                .orElseGet(() -> NotificationPreferencesResponse.builder()
                        .aiMatch(true)
                        .newsletter(false)
                        .recruiterVisible(true)
                        .build());
    }

    @Override
    @Transactional
    public NotificationPreferencesResponse updateNotificationPreferences(String email,
                                                                         NotificationPreferencesRequest request) {
        User user = requireUser(email);
        UserNotificationPreference preference = notificationPreferenceRepository.findById(user.getId())
                .orElseGet(() -> UserNotificationPreference.builder().userId(user.getId()).build());
        preference.setAiMatch(Boolean.TRUE.equals(request.getAiMatch()));
        preference.setNewsletter(Boolean.TRUE.equals(request.getNewsletter()));
        preference.setRecruiterVisible(Boolean.TRUE.equals(request.getRecruiterVisible()));
        preference.setUpdatedAt(LocalDateTime.now());
        return toResponse(notificationPreferenceRepository.save(preference));
    }

    @Override
    @Transactional
    public void deactivateAccount(String email, PasswordConfirmRequest request) {
        User user = requireUser(email);
        verifyPassword(user, request.getPassword());
        user.setDeactivatedAt(LocalDateTime.now());
        user.setTokenVersion(user.getTokenVersion() + 1);
        userRepository.save(user);
        userSessionService.revokeAll(user.getId());
    }

    @Override
    @Transactional
    public void deleteAccount(String email, DeleteAccountRequest request) {
        User user = requireUser(email);
        verifyPassword(user, request.getPassword());
        if (!"XOA".equals(request.getConfirmText())) {
            throw new BadRequestException("Vui lòng nhập đúng XOA để xác nhận xóa tài khoản");
        }
        user.setDeletedAt(LocalDateTime.now());
        user.setDeactivatedAt(null);
        user.setTokenVersion(user.getTokenVersion() + 1);
        userRepository.save(user);
        userSessionService.revokeAll(user.getId());
    }

    private OauthLinkResponse linkIdentity(User user, OauthIdentity identity) {
        String providerUserId = identity.providerUserId() == null ? "" : identity.providerUserId().trim();
        if (providerUserId.isEmpty()) {
            throw new BadRequestException(
                    "Không đọc được định danh tài khoản " + providerLabel(identity.provider()));
        }
        Optional<UserOauthLink> byProviderUser = userOauthLinkRepository
                .findByProviderAndProviderUserId(identity.provider(), providerUserId);
        if (byProviderUser.isPresent() && !byProviderUser.get().getUserId().equals(user.getId())) {
            throw new ConflictException("Tài khoản " + providerLabel(identity.provider())
                    + " này đã được liên kết với một tài khoản khác");
        }
        UserOauthLink link = userOauthLinkRepository
                .findByUserIdAndProvider(user.getId(), identity.provider())
                .orElseGet(() -> UserOauthLink.builder()
                        .userId(user.getId())
                        .provider(identity.provider())
                        .build());
        link.setProviderUserId(providerUserId);
        link.setProviderEmail(blankToNull(identity.email()));
        link.setProviderUsername(blankToNull(identity.username()));
        link.setLinkedAt(LocalDateTime.now());
        UserOauthLink saved = userOauthLinkRepository.save(link);

        boolean changed = false;
        if (identity.provider() == OauthProvider.GOOGLE && user.isGoogleUnlinked()) {
            user.setGoogleUnlinked(false);
            changed = true;
        }
        if (identity.provider() == OauthProvider.GITHUB && user.isGithubUnlinked()) {
            user.setGithubUnlinked(false);
            changed = true;
        }
        if (changed) {
            userRepository.save(user);
        }
        return toResponse(identity.provider(), saved);
    }

    private void verifyPassword(User user, String password) {
        if (!user.isPasswordSet()) {
            throw new BadRequestException("Tài khoản chưa có mật khẩu. "
                    + "Vui lòng đặt mật khẩu trước khi thực hiện thao tác này.");
        }
        if (password == null || !passwordEncoder.matches(password, user.getPassword())) {
            throw new BadRequestException("Mật khẩu xác nhận không đúng");
        }
    }

    private User requireUser(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));
    }

    private static NotificationPreferencesResponse toResponse(UserNotificationPreference preference) {
        return NotificationPreferencesResponse.builder()
                .aiMatch(preference.isAiMatch())
                .newsletter(preference.isNewsletter())
                .recruiterVisible(preference.isRecruiterVisible())
                .build();
    }

    private static OauthLinkResponse toResponse(OauthProvider provider, UserOauthLink link) {
        if (link == null) {
            return OauthLinkResponse.builder().provider(provider).connected(false).build();
        }
        return OauthLinkResponse.builder()
                .provider(provider)
                .connected(true)
                .providerEmail(link.getProviderEmail())
                .providerUsername(link.getProviderUsername())
                .linkedAt(link.getLinkedAt())
                .build();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    static String providerLabel(OauthProvider provider) {
        return provider == OauthProvider.GOOGLE ? "Google" : "GitHub";
    }
}
