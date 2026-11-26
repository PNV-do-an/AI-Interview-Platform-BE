package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.model.dto.response.ProgramSummaryResponse;

/**
 * Nhận xét tổng cho một study program (spec 2026-11-24 §13.3, §13.5, §13.6).
 * Số liệu luôn tính từ DB; phần diễn giải là 1 lần gọi AI được cache theo {@code ai_summary_at}.
 */
public interface ProgramSummaryService {

    ProgramSummaryResponse getSummary(Long userId, Long programId);
}
