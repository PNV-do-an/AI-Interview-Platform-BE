package com.aiinterview.platform.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** Đổi tên hiển thị của subtopic; {@code subtopic_key} là identity nên không đổi (spec §7.9). */
@Data
public class SubtopicRenameRequest {

    @NotBlank(message = "name không được để trống")
    @Size(max = 120, message = "name tối đa 120 ký tự")
    private String name;
}
