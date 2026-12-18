package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.enums.OauthProvider;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** Trạng thái liên kết một nhà cung cấp OAuth của tài khoản đang đăng nhập. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OauthLinkResponse {

    private OauthProvider provider;
    private boolean connected;
    private String providerEmail;
    private String providerUsername;
    private LocalDateTime linkedAt;
}
