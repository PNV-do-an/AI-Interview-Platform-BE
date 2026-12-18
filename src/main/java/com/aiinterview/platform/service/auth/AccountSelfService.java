package com.aiinterview.platform.service.auth;

import com.aiinterview.platform.model.dto.request.DeleteAccountRequest;
import com.aiinterview.platform.model.dto.request.NotificationPreferencesRequest;
import com.aiinterview.platform.model.dto.request.PasswordConfirmRequest;
import com.aiinterview.platform.model.dto.response.NotificationPreferencesResponse;
import com.aiinterview.platform.model.dto.response.OauthLinkResponse;
import com.aiinterview.platform.model.enums.OauthProvider;

import java.util.List;

/** Nghiệp vụ tự phục vụ của /account: liên kết OAuth, tùy chọn thông báo, tạm khóa, xóa mềm. */
public interface AccountSelfService {

    List<OauthLinkResponse> getOauthLinks(String email);

    OauthLinkResponse linkGoogle(String email, String idToken);

    OauthLinkResponse linkGithub(String email, String code, String redirectUri);

    void unlink(String email, OauthProvider provider);

    NotificationPreferencesResponse getNotificationPreferences(String email);

    NotificationPreferencesResponse updateNotificationPreferences(String email, NotificationPreferencesRequest request);

    /** Tạm khóa: đặt deactivatedAt, tăng tokenVersion, thu hồi mọi phiên. */
    void deactivateAccount(String email, PasswordConfirmRequest request);

    /** Xóa mềm: đặt deletedAt, tăng tokenVersion, thu hồi mọi phiên (admin restore được). */
    void deleteAccount(String email, DeleteAccountRequest request);
}
