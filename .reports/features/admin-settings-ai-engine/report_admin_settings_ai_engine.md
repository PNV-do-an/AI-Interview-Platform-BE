# Báo cáo triển khai — Cấu hình hệ thống & AI Engine

- Trạng thái: **Hoàn tất code + test — dừng để người dùng review**
- Nhánh: `feature/admin-settings-ai-engine` (BE + FE, tách từ `dev`)
- Ngày: 2026-12-06
- Đặc tả: [`acceptance-criteria.md`](./acceptance-criteria.md) trong cùng thư mục
- Chưa commit / chưa push / chưa tạo MR — theo lựa chọn "dừng sau báo cáo" của người dùng

---

## 1. Tóm tắt kết quả

Đã hoàn thiện trang `/admin/settings` bằng dữ liệu thật và nối toàn bộ tham số AI Interview vào luồng phỏng vấn thật:

| Hạng mục | Trước | Sau |
|---|---|---|
| Logo | Nút disabled + icon demo | Upload/preview/xóa logo thật, lưu data URL trong DB |
| Hạ tầng kết nối AI | Số bịa + nhãn `Demo` | Số thật 24h từ `ai_usage_log` + pool Hikari + trạng thái API key |
| Phiên bản | Cứng `v2.4.0-prod (demo)` | `meta.version` từ `APP_VERSION`, mặc định `2.5.4` |
| Prompt AI | Có trong DB, không có UI | Ô nhập ≤ 2000 ký tự, nối vào system prompt mọi lời gọi AI |
| Số câu / thời gian / STT / model | Chỉ lưu | Có hiệu lực khi mở phiên, đổi không cần restart |
| Bật/tắt AI Interview | Chỉ lưu | Chặn `POST /mock-interviews` bằng 503, FE hiện banner |

---

## 2. Thay đổi phía Backend (`AI-Interview-Platform-BE`)

### 2.1 Cấu hình & logo

| File | Thay đổi |
|---|---|
| `resources/db/migration/V2026120602__admin_settings_logo_and_runtime.sql` | **Mới** — đổi `system_settings.setting_value` sang `MEDIUMTEXT` để chứa logo base64 tới ~2.7MB |
| `controller/admin/AdminSettingsController.java` | Thêm `GET/PUT/DELETE /settings/logo`, `GET /settings/ai-health` |
| `service/admin/AdminSettingsService.java` | Thêm `getLogo/updateLogo/deleteLogo/getAiHealth` |
| `service/admin/impl/AdminSettingsServiceImpl.java` | Validate data URL PNG/JPG/WEBP/SVG ≤ 2MB, audit, xóa logo; health 24h + Hikari pool; `meta.version`; `aiRuntimeSettings.clearCache()` sau khi lưu |
| `model/dto/request/SettingsLogoRequest.java` | **Mới** — `{logoUrl}` bắt buộc |
| `model/dto/response/SettingsLogoResponse.java` | **Mới** — `logoUrl/updatedAt/updatedBy` |
| `model/dto/response/AiHealthResponse.java` | **Mới** — provider/model/request/success/latency/token/pool/runtime/checkedAt |
| `model/dto/response/AdminSettingsResponse.java` | `Meta` thêm `version` |
| `resources/application.yml` | Thêm `app.version: ${APP_VERSION:2.5.4}` |

### 2.2 Runtime AI

| File | Thay đổi |
|---|---|
| `service/admin/AiRuntimeSettings.java` | **Mới** — cache 30s cho 6 tham số AI; `clearCache()`; lỗi DB thì dùng mặc định an toàn |
| `model/repository/AiUsageLogRepository.java` | Thêm `summarizeSince` (JPQL aggregate) + projection `UsageSummary` |
| `service/ai/credit/AiExecutionTemplate.java` | Nối `ai.promptConfig` vào system prompt; map evaluator cho `AI_INTERVIEW_EVALUATE`/`STUDY_EVAL_ANSWER`; ghi model thực tế vào `ai_usage_log` |
| `service/interview/impl/MockInterviewServiceImpl.java` | Gate 503; `getRuntimeConfig(candidate)` kẹp theo gói; `questionCount = 0` ⇒ mặc định admin; kẹp `durationSec`; trả `maxAnswerSeconds/sttEnabled` ở mọi call site |
| `service/interview/MockInterviewService.java` | Đổi chữ ký `getRuntimeConfig(User)` |
| `controller/interview/MockInterviewController.java` | `GET /config` (ROLE_USER) truyền user hiện tại |
| `model/dto/response/InterviewRuntimeConfigResponse.java` | **Mới** — `interviewEnabled/defaultQuestionCount/maxAnswerSeconds/sttEnabled` |
| `model/dto/request/StartInterviewRequest.java` | `questionCount` default `0`, `@Min(0)`; 0 = mặc định admin |
| `model/dto/response/InterviewSessionResponse.java` | Thêm `maxAnswerSeconds/sttEnabled` (mặc định 180/true trong `from`) |

### 2.3 Test

| File | Thay đổi |
|---|---|
| `MockInterviewServiceImplTest.java` | Thêm mock `AiRuntimeSettings`; test gate 503; test default câu theo admin; **mới**: test kẹp config theo gói FREE (10 → 5) và test kẹp câu nền AVATAR (10 → 5) |
| `AiExecutionTemplateTest.java` | Constructor mới + stub runtime; test nối prompt; test `GPT4O_ENTERPRISE` → `gpt-4o` trong request **và** usage log |
| `controller/AdminSettingsIntegrationTest.java` | Thêm 4 test: logo PUT/GET/DELETE + không lẫn vào payload chính; logo sai định dạng → 422; ai-health zero-usage trả số thật; 401/403 cho logo & ai-health |

---

## 3. Thay đổi phía Frontend (`AI-Interview-Platform-FE`)

| File | Thay đổi |
|---|---|
| `models/AdminConsole.model.ts` | `meta.version`, `SettingsLogo`, `AiHealth` |
| `services/admin.service.ts` | `getLogo/updateLogo/deleteLogo/getAiHealth` |
| `views/pages/AdminSystemSettingsPage.tsx` | Logo thật (input file, preview, xóa, lỗi riêng); health card real; version thật; textarea prompt 2000 ký tự + đếm ký tự; bỏ nhãn Demo |
| `models/Interview.model.ts` | `InterviewRuntimeConfig`; `maxAnswerSeconds/sttEnabled` trên `InterviewSession` |
| `services/interview.service.ts` | `getConfig()` |
| `controllers/useMockInterviewController.ts` | `config` + `fetchRuntimeConfig()` |
| `views/pages/MockInterviewsPage.tsx` | Đọc config, set số câu mặc định, banner khi AI tắt, chip `{maxAnswerSeconds}s mỗi câu`, ghi chú khi STT tắt |
| `views/pages/AvatarInterviewSessionPage.tsx` | Countdown `Còn mm:ss` theo `maxAnswerSeconds`, cảnh báo đỏ ≤ 30s, tự nộp khi hết giờ (một lần/lượt), tắt micro + hiện textarea khi `sttEnabled=false` |
| `views/pages/MockInterviewSessionPage.tsx` | Hiển thị `elapsed / tối đa maxAnswerSeconds` |

---

## 4. Kết quả kiểm thử

| Lệnh / phạm vi | Kết quả |
|---|---|
| `mvn -Dtest=MockInterviewServiceImplTest,AiExecutionTemplateTest test` | **PASS** (`EXIT=0`) |
| `mvn -Dtest=AdminSettingsIntegrationTest test` (Testcontainers MySQL 8.0 + Flyway, sau mở rộng 4 test mới) | **PASS — 11/11**, Failures 0, Errors 0 |
| `npx tsc --noEmit` (FE) | **PASS** |
| `npm run build` (FE) | **PASS** (`EXIT=0`; chỉ warning ESLint có sẵn từ trước) |

Báo cáo Surefire:
```
Test set: com.aiinterview.platform.controller.AdminSettingsIntegrationTest
Tests run: 7, Failures: 0, Errors: 0, Skipped: 0
```

---

## 5. Ma trận hành vi sau thay đổi

| Tình huống | Hành vi |
|---|---|
| Admin tắt `ai.interviewEnabled` | `POST /mock-interviews` → 503, không tạo phiên; FE hiện banner và chặn nút |
| Client gửi `questionCount: 0` | Dùng `ai.defaultQuestionCount`, kẹp theo trần gói; phiên lưu/hiển thị đúng |
| Client gửi `questionCount` > trần gói | 400 như cũ |
| `ai.maxAnswerSeconds = 120` | Phiên trả 120; AVATAR đếm ngược 2:00; hết giờ tự nộp câu đang gõ |
| `ai.sttEnabled = false` | FE không mở micro, hiện textarea; không gọi Web Speech |
| `ai.promptConfig` có nội dung | Nối vào cuối system prompt mọi lời gọi completion phía Java; transcribe không bị ảnh hưởng |
| `ai.evaluatorModel = GPT4O_ENTERPRISE` | Chỉ feature chấm điểm dùng `gpt-4o` khi provider `openai`; log ghi đúng model |
| Upload logo > 2MB | FE chặn; gọi thẳng API → 422 `detail.logoUrl` |
| Gọi health/logo khi là STAFF | 403 |

---

## 6. Việc cần người dùng lưu ý khi review

1. **Notification toggles vẫn chỉ lưu DB** — chưa có consumer gửi email/nhắc lịch. Đây là phạm vi đã chốt, không phải lỗi.
2. **`/admin/rubrics` và `/admin/analytics` vẫn static** — ngoài phạm vi đợt này.
3. **Logo chưa áp ra header toàn site** — hiện chỉ lưu và hiển thị trong trang settings; muốn áp ra ngoài cần endpoint public (đợt sau).
4. **Prompt AI chỉ áp cho backend Java** — Python avatar service (`app/llm.py`) không nhận `ai.promptConfig`.
5. **STT server-side** (`/api/v1/ai-interview/transcribe`) vẫn theo `ai_feature_config` riêng; toggle `ai.sttEnabled` hiện có hiệu lực ở FE (Web Speech API).
6. **Testcontainers cần Docker** — đã chạy được trên máy này; CI cần Docker daemon.
7. Nhánh mới chỉ có thay đổi ở **working tree**, chưa commit/push trong phiên này.

---

## 7. Gợi ý kiểm thử thủ công (nếu muốn xem trực quan)

1. `GET /admin/settings`: logo default (icon), chip `v2.5.4`, health card có số thật hoặc "Chưa có số liệu".
2. Upload một ảnh PNG nhỏ → preview đổi; refresh trang vẫn còn; bấm Xóa → về icon.
3. Nhập prompt, Lưu; mở phiên chấm điểm và kiểm tra `ai_usage_log`/log AI.
4. Tắt AI Interview → mở `/mock-interviews` thấy banner; gọi API trực tiếp nhận 503.
5. Đổi thời gian 120s → vào phòng avatar xem đếm ngược và tự nộp.
6. Tắt STT → vào phòng avatar, micro không tự mở, gõ câu trả lời và gửi.

---

## 8. Bước tiếp theo

Chờ người dùng review. Khi người dùng nói **"gộp nhánh"**, sẽ:
1. Commit thay đổi ở cả 2 repo với message mô tả feature.
2. Push nhánh `feature/admin-settings-ai-engine`.
3. Tạo MR vào `dev` cho từng repo và gộp theo quy trình dự án.
