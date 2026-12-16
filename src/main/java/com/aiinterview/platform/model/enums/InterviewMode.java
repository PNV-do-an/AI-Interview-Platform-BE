package com.aiinterview.platform.model.enums;

public enum InterviewMode {
    MOCK,
    KNOWLEDGE,
    /**
     * Phỏng vấn với avatar AI (spec 012). Câu hỏi do AI service sinh trong lúc hội thoại,
     * FE relay transcript về đây bằng JWT của chính ứng viên; BE không sinh câu hỏi trước.
     * Giữ lại để đọc các phiên cũ; UI mới không còn mở mode này.
     */
    AVATAR,
    /**
     * Phỏng vấn thoại thời gian thực bằng Gemini Live. BE dựng interview context từ CV + JD
     * và cấp ephemeral token; FE nối thẳng tới Live API, relay transcript về như AVATAR.
     */
    AI_LIVE
}
