package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.model.dto.response.SkillOptionResponse;

import java.util.List;

/** Bước 1 của luồng study: user chọn skill + level từ CV trước khi sinh program (§7.10). */
public interface SkillOptionService {

    List<SkillOptionResponse> getSkillOptions(Long userId);
}
