package com.aiinterview.platform.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class CvTemplateRequest {

    /** Mã template bất biến; bắt buộc khi tạo, bỏ qua khi cập nhật. */
    @Size(max = 50)
    private String id;

    @NotBlank(message = "Tên template không được để trống")
    @Size(max = 120)
    private String name;

    @Size(max = 500)
    private String description;

    @NotBlank(message = "Layout không được để trống")
    private String layoutKey;

    private Boolean active;

    private Integer sortOrder;
}
