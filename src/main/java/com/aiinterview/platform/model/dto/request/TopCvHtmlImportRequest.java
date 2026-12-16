package com.aiinterview.platform.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Import JD từ HTML do admin lưu/copy từ trình duyệt khi TopCV/ITviec chặn bot (Cloudflare 403).
 * URL dùng để xác định nguồn + kiểm tra là trang chi tiết tin tuyển dụng.
 */
@Data
public class TopCvHtmlImportRequest {

    @NotBlank(message = "URL không được để trống")
    @Size(max = 2000, message = "URL tối đa 2000 ký tự")
    private String url;

    @NotBlank(message = "HTML không được để trống")
    @Size(max = 2_000_000, message = "HTML tối đa 2 triệu ký tự")
    private String html;
}
