package com.aiinterview.platform.service.interview;

import java.util.List;

/**
 * Interview context của một phiên AI_LIVE: đầu vào cho system instruction của Gemini Live
 * và cho bước sinh báo cáo cuối buổi.
 *
 * <p>Được dựng tất định từ CV đã phân tích ({@code user_cv}) + JD, không gọi AI, nên mở phiên
 * không phụ thuộc API key hay credit.</p>
 */
public record InterviewContext(
        String language,
        int maxMinutes,
        int targetQuestions,
        String candidateSummary,
        List<String> skills,
        List<String> experienceHighlights,
        List<String> educationHighlights,
        List<String> jobRequirements,
        List<String> focusTopics) {
}
