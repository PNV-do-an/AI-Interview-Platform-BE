package com.aiinterview.platform.controller.user;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.response.ApiResponse;
import com.aiinterview.platform.model.dto.request.DeleteAccountRequest;
import com.aiinterview.platform.model.dto.request.GithubLinkRequest;
import com.aiinterview.platform.model.dto.request.GoogleLinkRequest;
import com.aiinterview.platform.model.dto.request.NotificationPreferencesRequest;
import com.aiinterview.platform.model.dto.request.PasswordConfirmRequest;
import com.aiinterview.platform.model.dto.response.NotificationPreferencesResponse;
import com.aiinterview.platform.model.dto.response.OauthLinkResponse;
import com.aiinterview.platform.model.enums.OauthProvider;
import com.aiinterview.platform.service.auth.AccountSelfService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;

/** Self-service /account: liên kết OAuth, tùy chọn thông báo, tạm khóa & xóa mềm tài khoản. */
@RestController
@RequestMapping("/api/user")
@RequiredArgsConstructor
public class AccountController {

    private final AccountSelfService accountSelfService;

    @GetMapping("/oauth-links")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<OauthLinkResponse>>> oauthLinks(Authentication authentication) {
        return ResponseEntity.ok(ApiResponse.success("ok",
                accountSelfService.getOauthLinks(authentication.getName())));
    }

    @PostMapping("/oauth-links/google")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<OauthLinkResponse>> linkGoogle(
            Authentication authentication, @Valid @RequestBody GoogleLinkRequest request) {
        OauthLinkResponse response = accountSelfService.linkGoogle(authentication.getName(), request.getIdToken());
        return ResponseEntity.ok(ApiResponse.success("Đã liên kết tài khoản Google", response));
    }

    @PostMapping("/oauth-links/github")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<OauthLinkResponse>> linkGithub(
            Authentication authentication, @Valid @RequestBody GithubLinkRequest request) {
        OauthLinkResponse response = accountSelfService.linkGithub(
                authentication.getName(), request.getCode(), request.getRedirectUri());
        return ResponseEntity.ok(ApiResponse.success("Đã liên kết tài khoản GitHub", response));
    }

    @DeleteMapping("/oauth-links/{provider}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Void>> unlink(Authentication authentication,
                                                    @PathVariable String provider) {
        OauthProvider resolved;
        try {
            resolved = OauthProvider.valueOf(provider.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException e) {
            throw new BadRequestException("Nhà cung cấp liên kết không được hỗ trợ");
        }
        accountSelfService.unlink(authentication.getName(), resolved);
        return ResponseEntity.ok(ApiResponse.success(
                "Đã hủy liên kết tài khoản " + (resolved == OauthProvider.GOOGLE ? "Google" : "GitHub"), null));
    }

    @GetMapping("/notification-preferences")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<NotificationPreferencesResponse>> notificationPreferences(
            Authentication authentication) {
        return ResponseEntity.ok(ApiResponse.success("ok",
                accountSelfService.getNotificationPreferences(authentication.getName())));
    }

    @PutMapping("/notification-preferences")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<NotificationPreferencesResponse>> updateNotificationPreferences(
            Authentication authentication, @Valid @RequestBody NotificationPreferencesRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Đã lưu cài đặt thông báo",
                accountSelfService.updateNotificationPreferences(authentication.getName(), request)));
    }

    @PostMapping("/deactivate")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Void>> deactivate(Authentication authentication,
                                                        @Valid @RequestBody PasswordConfirmRequest request) {
        accountSelfService.deactivateAccount(authentication.getName(), request);
        return ResponseEntity.ok(ApiResponse.success(
                "Đã tạm khóa tài khoản. Đăng nhập lại bất cứ lúc nào để mở khóa.", null));
    }

    @PostMapping("/account/delete")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Void>> deleteAccount(Authentication authentication,
                                                           @Valid @RequestBody DeleteAccountRequest request) {
        accountSelfService.deleteAccount(authentication.getName(), request);
        return ResponseEntity.ok(ApiResponse.success("Đã xóa tài khoản", null));
    }
}
