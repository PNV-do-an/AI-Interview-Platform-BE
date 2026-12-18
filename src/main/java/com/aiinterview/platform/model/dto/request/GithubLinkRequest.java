package com.aiinterview.platform.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class GithubLinkRequest {

    @NotBlank(message = "Thiếu mã ủy quyền GitHub")
    private String code;

    private String redirectUri;
}
