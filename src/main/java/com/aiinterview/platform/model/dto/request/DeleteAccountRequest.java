package com.aiinterview.platform.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/** POST /api/user/account/delete — xác nhận mật khẩu + gõ đúng XOA. */
@Data
public class DeleteAccountRequest {

    @NotBlank(message = "Mật khẩu xác nhận không được để trống")
    private String password;

    @NotBlank(message = "Vui lòng nhập XOA để xác nhận xóa tài khoản")
    @Pattern(regexp = "XOA", message = "Vui lòng nhập đúng XOA để xác nhận xóa tài khoản")
    private String confirmText;
}
