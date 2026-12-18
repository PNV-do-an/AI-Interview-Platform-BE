package com.aiinterview.platform.model.dto.response;

import lombok.Getter;
import lombok.Setter;

public class ProfileResponse {

    @Setter @Getter private String email;
    @Setter @Getter private String fullName;
    @Setter @Getter private String phone;
    @Setter @Getter private int counterFail;
    @Setter @Getter private String role;
    /** Ảnh đại diện dạng data URL; null = chưa có ảnh. */
    @Setter @Getter private String avatar;
    /** true = tài khoản đã kích hoạt và không còn token xác thực email chờ dùng. */
    @Setter @Getter private boolean emailVerified;
    @Setter @Getter private boolean twoFactorEnabled;
    /** false = tài khoản social chưa đặt mật khẩu thật. */
    @Setter @Getter private boolean passwordSet;

    public ProfileResponse(String email, String fullName, String phone, int counterFail, String role,
                           String avatar, boolean emailVerified, boolean twoFactorEnabled, boolean passwordSet) {
        this.email = email;
        this.fullName = fullName;
        this.phone = phone;
        this.counterFail = counterFail;
        this.role = role;
        this.avatar = avatar;
        this.emailVerified = emailVerified;
        this.twoFactorEnabled = twoFactorEnabled;
        this.passwordSet = passwordSet;
    }
}
