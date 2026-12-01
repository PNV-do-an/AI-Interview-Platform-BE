package com.aiinterview.platform.model.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Danh mục vị trí cho dropdown của STAFF.
 *
 * <p>{@code positions} là từng dòng {@code position_catalog} — mỗi dòng chỉ có MỘT level nên FE không
 * lấy level từ đây để dựng dropdown; {@code availableLevels} trả một lần ở cấp response cho việc đó.</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PositionOptionsResponse {

    private List<String> availableLevels;

    private List<Option> positions;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Option {

        private Long positionId;

        private String name;

        /** Slug của catalog — cũng là khóa gom JD khi tính phần NEED HAVE "chung". */
        private String key;

        private String level;
    }
}
