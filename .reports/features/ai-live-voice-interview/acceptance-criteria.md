# Acceptance Criteria — AI Live voice interview

- Slug: `ai-live-voice-interview`
- Scope: Full-stack (BE + FE)
- Decisions (chốt 2026-12-14): AI_LIVE thay riêng AVATAR; chưa có Gemini key nên code với placeholder; FE nối Gemini Live trực tiếp bằng ephemeral token; báo cáo = 5 tiêu chí rubric + nội dung AI; bắt buộc CV mới nhất; ngôn ngữ `vi-VN`.
- Status: implemented; live Gemini call chưa verify được vì thiếu `GEMINI_API_KEY`.

## AC1 — Mở phiên từ CV mới nhất + JD
Given ứng viên đã có CV đã phân tích và chọn một tin tuyển dụng
When bắt đầu phiên `AI_LIVE`
Then BE tạo `interview_sessions` mode `AI_LIVE`, gắn `cv_id` của CV mới nhất, `job_id`, áp plan/daily limit như các mode khác.
Given ứng viên chưa có CV
When bắt đầu phiên `AI_LIVE`
Then BE trả 400 với thông báo cần tải CV trước, không tạo phiên.

## AC2 — Tạo interview context
Given phiên `AI_LIVE` vừa tạo
When BE chuẩn bị phiên
Then BE dựng `InterviewContext` (skills, kinh nghiệm, học vấn, yêu cầu JD, chủ đề đào sâu, ngôn ngữ, thời lượng tối đa) từ `user_cv.parsed_*` + JD và lưu JSON vào `interview_sessions.context_json`.
Given JSON CV bị hỏng/thiếu
When dựng context
Then phiên vẫn mở được với context tối thiểu (không chặn phỏng vấn).

## AC3 — Cấp ephemeral token an toàn
Given phiên `AI_LIVE` đang `IN_PROGRESS` của chính ứng viên
When FE gọi `POST /api/v1/mock-interviews/{id}/live-token`
Then BE mint token Gemini Live (1 lần dùng, TTL cấu hình) và trả `{token, model, websocketUrl, voiceName, language, maxMinutes, expiresAt, setup}`; API key gốc không bao giờ xuống FE.
Given phiên của người khác / đã kết thúc / không phải `AI_LIVE`
Then BE trả 403/400 tương ứng; endpoint có rate limit theo user.

## AC4 — Phỏng vấn thoại thời gian thực
Given FE có token hợp lệ và quyền micro
When kết nối WebSocket `BidiGenerateContentConstrained` và gửi `setup`
Then AI chào và hỏi bằng giọng nói tiếng Việt theo context; FE stream PCM16 16kHz từ micro và phát PCM16 24kHz trả lời.
Given AI đang nói
When ứng viên ngắt lời hoặc bấm tắt micro
Then audio đang phát dừng ngay (interrupt) / micro bị tắt, trạng thái UI phản ánh đúng.

## AC5 — Lưu transcript theo lượt
Given cuộc gọi đang chạy
When một lượt hỏi-đáp hoàn tất
Then FE gửi `POST /{id}/answer` với `{questionText, answerText, questionIndex, confirm:true}` tuần tự; BE upsert theo `questionIndex`, chặn lượt chưa tới và lượt đã chốt.
Given mất kết nối giữa chừng
Then các lượt đã lưu vẫn còn; FE tự nối lại tối đa 2 lần bằng `sessionResumption` handle để tiếp tục đúng ngữ cảnh, hết lượt thử thì hiện lỗi + nút thử lại và không mất transcript đang hiển thị.

## AC5b — Tự kết thúc khi đủ số câu
Given buổi gọi đang chạy và ứng viên đã chốt đủ `questionCount` câu
When lượt hội thoại hoàn tất
Then FE yêu cầu AI nói lời kết ngắn, rồi tự gọi kết thúc và chuyển sang báo cáo (không cần bấm tay).

## AC6 — Kết thúc và báo cáo AI
Given buổi gọi đang chạy
When ứng viên bấm kết thúc hoặc chạm `AI_LIVE_MAX_MINUTES`
Then BE đóng phiên (`COMPLETED`), gọi Gemini chấm 5 chiều rubric + strengths/improvements + nhận xét từng lượt, lưu `interview_report` và feedback vào `interview_answers`.
Given AI lỗi (thiếu key, hết credit, output sai)
Then BE fallback rubric tất định (`AvatarReportEvaluator`) để phiên luôn có báo cáo, không trả 500 cho thao tác kết thúc.

## AC7 — Hiển thị báo cáo
Given phiên `AI_LIVE` đã kết thúc
When mở trang kết quả
Then trang dùng chung luồng báo cáo rubric voice (như AVATAR cũ) và hiển thị điểm 5 chiều + nhận xét từng câu.

## AC8 — Hub & lịch sử
Given ứng viên vào `/mock-interviews`
Then card "Video call với AI" được thay bằng card "Gọi thoại với AI", nút bắt đầu disabled khi chưa có CV kèm link tải CV; các phiên AVATAR cũ vẫn xem lại được trong lịch sử/kết quả.

## AC9 — Cấu hình
Given dev/ops
When cấu hình môi trường
Then `GEMINI_API_KEY`, `AI_LIVE_MODEL`, `AI_LIVE_VOICE`, `AI_LIVE_MAX_MINUTES`, `AI_LIVE_TOKEN_TTL_MINUTES` được đọc qua `application.yml` và forward qua compose; thiếu key thì endpoint mint token trả lỗi rõ ràng, không lộ secret, không log audio/PII.
