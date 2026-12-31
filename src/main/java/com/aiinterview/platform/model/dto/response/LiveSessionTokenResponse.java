package com.aiinterview.platform.model.dto.response;

import lombok.Builder;
import lombok.Data;

import java.time.Instant;
import java.util.Map;

/**
 * Phiên Gemini Live do BE cấp cho ứng viên: ephemeral token ngắn hạn thay cho API key.
 *
 * <p>{@code setup} là đúng message {@code setup} FE phải gửi ngay sau khi mở WebSocket,
 * khớp với cấu hình BE đã khoá vào token (model, voice, system instruction, transcript).</p>
 */
@Data
@Builder
public class LiveSessionTokenResponse {

    /** Giá trị {@code name} do Gemini trả về; dùng làm {@code access_token} khi nối WebSocket. */
    private String token;
    /** Model id không kèm tiền tố {@code models/}, ví dụ {@code gemini-4-live}. */
    private String model;
    /** URL WebSocket đầy đủ (chưa kèm token) tới endpoint constrained của Live API. */
    private String websocketUrl;
    private String voiceName;
    /** BCP-47, mặc định {@code vi-VN}. */
    private String language;
    /** Trần thời lượng buổi phỏng vấn (phút) do cấu hình quyết định. */
    private int maxMinutes;
    /** Số lần lệch chủ đề tối đa trước khi tự động kết thúc cuộc gọi để tránh tiêu hao token. */
    private int maxOffTopicStrikes;
    private Instant expiresAt;
    /** Message {@code setup} FE gửi sau khi kết nối: {@code { "setup": <map này> }}. */
    private Map<String, Object> setup;
}
