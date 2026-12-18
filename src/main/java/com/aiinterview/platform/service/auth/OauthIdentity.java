package com.aiinterview.platform.service.auth;

import com.aiinterview.platform.model.enums.OauthProvider;

/** Danh tính đã xác minh từ nhà cung cấp OAuth (Google/GitHub). */
public record OauthIdentity(
        OauthProvider provider,
        String providerUserId,
        String email,
        String username,
        String name
) {
}
