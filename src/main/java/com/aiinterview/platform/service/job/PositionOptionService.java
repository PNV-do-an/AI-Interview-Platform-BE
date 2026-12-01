package com.aiinterview.platform.service.job;

import com.aiinterview.platform.model.dto.response.PositionOptionsResponse;

/** Danh mục vị trí + level cho dropdown nhập JD của STAFF. */
public interface PositionOptionService {

    /**
     * @param query từ khóa theo tên vị trí; rỗng/null thì lấy theo alphabet
     * @param limit số vị trí tối đa, sẽ bị chặn trong khoảng 1..50
     */
    PositionOptionsResponse options(String query, int limit);
}
