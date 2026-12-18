package com.aiinterview.platform.model.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Tùy chọn thông báo & hiển thị hồ sơ; chưa lưu dòng nào thì trả mặc định true/false/true. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationPreferencesResponse {

    private boolean aiMatch;
    private boolean newsletter;
    private boolean recruiterVisible;
}
