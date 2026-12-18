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
import com.aiinterview.platform.service.auth.GithubAuthInterface;
import com.aiinterview.platform.service.auth.GoogleAuthInterface;
import com.aiinterview.platform.service.auth.OauthIdentity;
import com.aiinterview.platform.service.auth.UserSessionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountSelfServiceImplTest {

    private static final String EMAIL = "candidate@example.com";

    @Mock private UserRepository userRepository;
    @Mock private UserOauthLinkRepository userOauthLinkRepository;
    @Mock private UserNotificationPreferenceRepository notificationPreferenceRepository;
    @Mock private GoogleAuthInterface googleAuthInterface;
    @Mock private GithubAuthInterface githubAuthInterface;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private UserSessionService userSessionService;

    @InjectMocks
    private AccountSelfServiceImpl service;

    private User user;

    @BeforeEach
    void setUp() {
        user = User.builder().id(5L).email(EMAIL).fullName("Candidate")
                .password("encoded").enabled(true).passwordSet(true).build();
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
    }

    @Test
    @DisplayName("Danh sách liên kết trả đủ Google + GitHub theo trạng thái thật")
    void getOauthLinks_mapsStoredLinks() {
        when(userOauthLinkRepository.findByUserIdAndProvider(5L, OauthProvider.GOOGLE))
                .thenReturn(Optional.of(UserOauthLink.builder()
                        .id(1L).userId(5L).provider(OauthProvider.GOOGLE)
                        .providerUserId("g-1").providerEmail(EMAIL)
                        .linkedAt(LocalDateTime.of(2026, 12, 1, 10, 0)).build()));
        when(userOauthLinkRepository.findByUserIdAndProvider(5L, OauthProvider.GITHUB))
                .thenReturn(Optional.empty());

        List<OauthLinkResponse> links = service.getOauthLinks(EMAIL);

        assertThat(links).hasSize(2);
        assertThat(links.get(0).getProvider()).isEqualTo(OauthProvider.GOOGLE);
        assertThat(links.get(0).isConnected()).isTrue();
        assertThat(links.get(0).getProviderEmail()).isEqualTo(EMAIL);
        assertThat(links.get(1).getProvider()).isEqualTo(OauthProvider.GITHUB);
        assertThat(links.get(1).isConnected()).isFalse();
    }

    @Test
    @DisplayName("Liên kết Google lưu provider id, email và xóa cờ đã hủy liên kết")
    void linkGoogle_success_linksAndClearsFlag() {
        user.setGoogleUnlinked(true);
        when(googleAuthInterface.verifyGoogleIdentity("id-token")).thenReturn(
                new OauthIdentity(OauthProvider.GOOGLE, "g-1", EMAIL, "", "Candidate"));
        when(userOauthLinkRepository.findByProviderAndProviderUserId(OauthProvider.GOOGLE, "g-1"))
                .thenReturn(Optional.empty());
        when(userOauthLinkRepository.findByUserIdAndProvider(5L, OauthProvider.GOOGLE))
                .thenReturn(Optional.empty());
        when(userOauthLinkRepository.save(any(UserOauthLink.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        OauthLinkResponse response = service.linkGoogle(EMAIL, "id-token");

        ArgumentCaptor<UserOauthLink> saved = ArgumentCaptor.forClass(UserOauthLink.class);
        verify(userOauthLinkRepository).save(saved.capture());
        assertThat(saved.getValue().getUserId()).isEqualTo(5L);
        assertThat(saved.getValue().getProvider()).isEqualTo(OauthProvider.GOOGLE);
        assertThat(saved.getValue().getProviderUserId()).isEqualTo("g-1");
        assertThat(saved.getValue().getProviderEmail()).isEqualTo(EMAIL);
        assertThat(saved.getValue().getLinkedAt()).isNotNull();
        assertThat(response.isConnected()).isTrue();
        assertThat(user.isGoogleUnlinked()).isFalse();
        verify(userRepository).save(user);
    }

    @Test
    @DisplayName("Không liên kết được provider id đã thuộc tài khoản khác")
    void linkGoogle_conflictWithAnotherUser_isRejected() {
        when(googleAuthInterface.verifyGoogleIdentity("id-token")).thenReturn(
                new OauthIdentity(OauthProvider.GOOGLE, "g-1", EMAIL, "", "Candidate"));
        when(userOauthLinkRepository.findByProviderAndProviderUserId(OauthProvider.GOOGLE, "g-1"))
                .thenReturn(Optional.of(UserOauthLink.builder()
                        .id(9L).userId(99L).provider(OauthProvider.GOOGLE)
                        .providerUserId("g-1").linkedAt(LocalDateTime.now()).build()));

        assertThatThrownBy(() -> service.linkGoogle(EMAIL, "id-token"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("đã được liên kết với một tài khoản khác");

        verify(userOauthLinkRepository, never()).save(any(UserOauthLink.class));
    }

    @Test
    @DisplayName("Token Google thiếu định danh sub không tạo được liên kết")
    void linkGoogle_withoutProviderUserId_isRejected() {
        when(googleAuthInterface.verifyGoogleIdentity("id-token")).thenReturn(
                new OauthIdentity(OauthProvider.GOOGLE, "  ", EMAIL, "", "Candidate"));

        assertThatThrownBy(() -> service.linkGoogle(EMAIL, "id-token"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Không đọc được định danh tài khoản Google");
    }

    @Test
    @DisplayName("Xác minh token Google thất bại khi liên kết trả 400 thay vì 401")
    void linkGoogle_invalidToken_isBadRequest() {
        when(googleAuthInterface.verifyGoogleIdentity("bad-token"))
                .thenThrow(new InvalidAccountException("Google token không hợp lệ"));

        assertThatThrownBy(() -> service.linkGoogle(EMAIL, "bad-token"))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Google token không hợp lệ");
        verify(userOauthLinkRepository, never()).save(any(UserOauthLink.class));
    }

    @Test
    @DisplayName("Xác minh mã GitHub thất bại khi liên kết trả 400 thay vì 401")
    void linkGithub_invalidCode_isBadRequest() {
        when(githubAuthInterface.verifyGithubIdentity("bad-code", "http://localhost:3000/account"))
                .thenThrow(new InvalidAccountException("GitHub từ chối mã ủy quyền"));

        assertThatThrownBy(() -> service.linkGithub(EMAIL, "bad-code", "http://localhost:3000/account"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("GitHub từ chối");
        verify(userOauthLinkRepository, never()).save(any(UserOauthLink.class));
    }

    @Test
    @DisplayName("Tài khoản chưa có mật khẩu không được hủy liên kết cuối cùng")
    void unlink_lastLinkWithoutPassword_isRejected() {
        user.setPasswordSet(false);
        UserOauthLink link = UserOauthLink.builder()
                .id(1L).userId(5L).provider(OauthProvider.GOOGLE)
                .providerUserId("g-1").linkedAt(LocalDateTime.now()).build();
        when(userOauthLinkRepository.findByUserIdAndProvider(5L, OauthProvider.GOOGLE))
                .thenReturn(Optional.of(link));
        when(userOauthLinkRepository.findByUserIdOrderByLinkedAtAsc(5L)).thenReturn(List.of(link));

        assertThatThrownBy(() -> service.unlink(EMAIL, OauthProvider.GOOGLE))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("chưa có mật khẩu");

        verify(userOauthLinkRepository, never()).delete(any(UserOauthLink.class));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    @DisplayName("Hủy liên kết khi còn provider khác thì ghi cờ unlinked và xóa dòng liên kết")
    void unlink_withAnotherProvider_setsFlag() {
        user.setPasswordSet(false);
        UserOauthLink google = UserOauthLink.builder()
                .id(1L).userId(5L).provider(OauthProvider.GOOGLE)
                .providerUserId("g-1").linkedAt(LocalDateTime.now()).build();
        UserOauthLink github = UserOauthLink.builder()
                .id(2L).userId(5L).provider(OauthProvider.GITHUB)
                .providerUserId("gh-1").linkedAt(LocalDateTime.now()).build();
        when(userOauthLinkRepository.findByUserIdAndProvider(5L, OauthProvider.GOOGLE))
                .thenReturn(Optional.of(google));
        when(userOauthLinkRepository.findByUserIdOrderByLinkedAtAsc(5L)).thenReturn(List.of(google, github));

        service.unlink(EMAIL, OauthProvider.GOOGLE);

        verify(userOauthLinkRepository).delete(google);
        assertThat(user.isGoogleUnlinked()).isTrue();
        assertThat(user.isGithubUnlinked()).isFalse();
        verify(userRepository).save(user);
    }

    @Test
    @DisplayName("Hủy liên kết chưa từng có trả 404")
    void unlink_missingLink_isNotFound() {
        when(userOauthLinkRepository.findByUserIdAndProvider(5L, OauthProvider.GITHUB))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.unlink(EMAIL, OauthProvider.GITHUB))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("Tùy chọn thông báo mặc định là true/false/true khi chưa lưu")
    void getNotificationPreferences_defaults() {
        when(notificationPreferenceRepository.findById(5L)).thenReturn(Optional.empty());

        NotificationPreferencesResponse response = service.getNotificationPreferences(EMAIL);

        assertThat(response.isAiMatch()).isTrue();
        assertThat(response.isNewsletter()).isFalse();
        assertThat(response.isRecruiterVisible()).isTrue();
    }

    @Test
    @DisplayName("Cập nhật tùy chọn thông báo lưu đúng 3 công tắc")
    void updateNotificationPreferences_persistsValues() {
        when(notificationPreferenceRepository.findById(5L)).thenReturn(Optional.empty());
        when(notificationPreferenceRepository.save(any(UserNotificationPreference.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        NotificationPreferencesRequest request = new NotificationPreferencesRequest();
        request.setAiMatch(false);
        request.setNewsletter(true);
        request.setRecruiterVisible(false);

        NotificationPreferencesResponse response = service.updateNotificationPreferences(EMAIL, request);

        ArgumentCaptor<UserNotificationPreference> saved = ArgumentCaptor.forClass(UserNotificationPreference.class);
        verify(notificationPreferenceRepository).save(saved.capture());
        assertThat(saved.getValue().getUserId()).isEqualTo(5L);
        assertThat(saved.getValue().isAiMatch()).isFalse();
        assertThat(saved.getValue().isNewsletter()).isTrue();
        assertThat(saved.getValue().isRecruiterVisible()).isFalse();
        assertThat(saved.getValue().getUpdatedAt()).isNotNull();
        assertThat(response.isNewsletter()).isTrue();
    }

    @Test
    @DisplayName("Tạm khóa: sai mật khẩu trả 400, không đổi trạng thái hay thu hồi phiên")
    void deactivate_wrongPassword_isRejected() {
        when(passwordEncoder.matches("wrong", "encoded")).thenReturn(false);
        PasswordConfirmRequest request = new PasswordConfirmRequest();
        request.setPassword("wrong");

        assertThatThrownBy(() -> service.deactivateAccount(EMAIL, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Mật khẩu xác nhận không đúng");

        assertThat(user.getDeactivatedAt()).isNull();
        verify(userRepository, never()).save(any(User.class));
        verify(userSessionService, never()).revokeAll(any());
    }

    @Test
    @DisplayName("Tạm khóa: đặt deactivatedAt, tăng tokenVersion, thu hồi mọi phiên")
    void deactivate_success_revokesSessions() {
        when(passwordEncoder.matches("password123", "encoded")).thenReturn(true);
        PasswordConfirmRequest request = new PasswordConfirmRequest();
        request.setPassword("password123");

        service.deactivateAccount(EMAIL, request);

        assertThat(user.getDeactivatedAt()).isNotNull();
        assertThat(user.getTokenVersion()).isEqualTo(1);
        verify(userRepository).save(user);
        verify(userSessionService).revokeAll(5L);
    }

    @Test
    @DisplayName("Xóa mềm: tài khoản chưa có mật khẩu bị từ chối")
    void delete_withoutPasswordSet_isRejected() {
        user.setPasswordSet(false);
        DeleteAccountRequest request = new DeleteAccountRequest();
        request.setPassword("anything");
        request.setConfirmText("XOA");

        assertThatThrownBy(() -> service.deleteAccount(EMAIL, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("chưa có mật khẩu");

        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    @DisplayName("Xóa mềm: cần đúng chữ XOA ở service")
    void delete_wrongConfirmText_isRejected() {
        when(passwordEncoder.matches("password123", "encoded")).thenReturn(true);
        DeleteAccountRequest request = new DeleteAccountRequest();
        request.setPassword("password123");
        request.setConfirmText("xoa");

        assertThatThrownBy(() -> service.deleteAccount(EMAIL, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("XOA");

        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    @DisplayName("Xóa mềm: đặt deletedAt, xóa deactivatedAt, tăng tokenVersion, thu hồi phiên")
    void delete_success_softDeletes() {
        user.setDeactivatedAt(LocalDateTime.now());
        user.setTokenVersion(2);
        when(passwordEncoder.matches("password123", "encoded")).thenReturn(true);
        DeleteAccountRequest request = new DeleteAccountRequest();
        request.setPassword("password123");
        request.setConfirmText("XOA");

        service.deleteAccount(EMAIL, request);

        assertThat(user.getDeletedAt()).isNotNull();
        assertThat(user.getDeactivatedAt()).isNull();
        assertThat(user.getTokenVersion()).isEqualTo(3);
        verify(userRepository).save(user);
        verify(userSessionService).revokeAll(5L);
    }
}
