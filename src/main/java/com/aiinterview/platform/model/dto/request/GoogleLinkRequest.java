package com.aiinterview.platform.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class GoogleLinkRequest {

    @NotBlank(message = "Thiếu token Google")
    private String idToken;
}
