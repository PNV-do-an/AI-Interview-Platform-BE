package com.aiinterview.platform.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** POST /api/user/deactivate — xác nhận mật khẩu hiện tại trước khi tạm khóa. */
@Data
public class PasswordConfirmRequest {

    @NotBlank(message = "Mật khẩu xác nhận không được để trống")
    private String password;
}
