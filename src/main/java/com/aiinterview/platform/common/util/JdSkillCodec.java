package com.aiinterview.platform.common.util;

import com.aiinterview.platform.model.dto.JdSkillRef;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * Chuyển bộ kỹ năng của JD sang/khỏi JSON để lưu trong cột TEXT.
 * Dùng Jackson thay vì attribute converter để tầng service kiểm soát được lỗi dữ liệu cũ:
 * chuỗi hỏng hoặc null đều trả về danh sách rỗng thay vì làm sập request đọc.
 */
public final class JdSkillCodec {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final TypeReference<List<JdSkillRef>> TYPE = new TypeReference<>() {
    };

    private JdSkillCodec() {
    }

    public static String encode(List<JdSkillRef> skills) {
        if (skills == null || skills.isEmpty()) {
            return "[]";
        }
        try {
            return MAPPER.writeValueAsString(skills);
        } catch (Exception ex) {
            throw new IllegalStateException("Không mã hóa được bộ kỹ năng của JD", ex);
        }
    }

    public static List<JdSkillRef> decode(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<JdSkillRef> decoded = MAPPER.readValue(json, TYPE);
            return decoded == null ? new ArrayList<>() : new ArrayList<>(decoded);
        } catch (Exception ex) {
            return new ArrayList<>();
        }
    }
}
