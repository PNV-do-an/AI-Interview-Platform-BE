package com.aiinterview.platform.model.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class NotificationPreferencesRequest {

    @NotNull(message = "Thiếu tùy chọn thông báo việc làm phù hợp")
    private Boolean aiMatch;

    @NotNull(message = "Thiếu tùy chọn bản tin hàng tuần")
    private Boolean newsletter;

    @NotNull(message = "Thiếu tùy chọn hiển thị hồ sơ với nhà tuyển dụng")
    private Boolean recruiterVisible;
}
