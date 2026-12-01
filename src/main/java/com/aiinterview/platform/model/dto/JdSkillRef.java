package com.aiinterview.platform.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Một kỹ năng bên trong bộ NEED HAVE / GOOD TO HAVE của JD.
 * {@code key} là khóa chuẩn hóa dùng để so khớp với CV, {@code name} là tên hiển thị keep nguyên
 * cách STAFF nhập để FE không phải map lại.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JdSkillRef {

    private String key;

    private String name;
}
