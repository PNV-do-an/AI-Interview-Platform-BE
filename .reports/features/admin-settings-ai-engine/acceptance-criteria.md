# Cấu hình hệ thống & AI Engine — Đặc tả nghiệm thu (as-built)

- Trạng thái: **Draft — chờ người dùng review**
- Nhánh: `feature/admin-settings-ai-engine` (tách từ `dev`, cả BE và FE)
- Ngày: 2026-12-06
- Nguồn: yêu cầu người dùng (hoàn thiện mục "Cấu hình & AI Engine") + đối chiếu code hiện có của spec 007
- Phạm vi đã chốt với người dùng: **Settings + áp dụng tham số AI Interview vào luồng phỏng vấn thật**

---

## 1. Bối cảnh & mục tiêu

Trang `/admin/settings` trước đây đã lưu được 14 khóa cấu hình nhưng còn:

1. Ô **logo** chỉ là nút disabled + icon tĩnh, ảnh là demo.
2. Khối **"Hạ tầng kết nối AI"** hiển thị số bịa (`24ms`, `38%`, `14/50`) và có nhãn `Demo`.
3. Phiên bản hiển thị cứng `v2.4.0-prod (demo)`.
4. Khóa `ai.promptConfig` có trong DB nhưng **không có ô nhập** trên UI.
5. Các tham số AI (`interviewEnabled`, `defaultQuestionCount`, `maxAnswerSeconds`, `evaluatorModel`, `sttEnabled`, `promptConfig`) **chỉ được lưu**, chưa tác động luồng phỏng vấn thật.

Mục tiêu đợt này: mọi thứ hiển thị trên trang phải là **dữ liệu thật**, và các tham số AI phải **có hiệu lực thực tế** trong phòng phỏng vấn, có thể thay đổi mà không cần restart.

---

## 2. Trong phạm vi / Ngoài phạm vi

| Trong phạm vi (đợt này) | Ngoài phạm vi (đợt này) |
|---|---|
| Logo thật: upload/preview/xóa, lưu data URL, endpoint riêng | Đồng bộ logo ra header/footer toàn site (chưa có endpoint public) |
| Thẻ "Hạ tầng kết nối AI" dùng số liệu thật 24h + pool DB | Dashboard analytics AI chuyên sâu, biểu đồ lịch sử |
| `meta.version` lấy từ cấu hình `app.version` | Quản lý version/rollout theo môi trường |
| Ô Prompt AI (2000 ký tự) trên UI | Trình soạn prompt theo từng feature, versioning prompt |
| Áp tham số AI Interview vào `POST /mock-interviews` và phiên AVATAR/MOCK/KNOWLEDGE | Sửa prompt nghiệp vụ nội dung của từng feature AI |
| Gate bật/tắt AI Interview + config cho FE | Áp `ai.sttEnabled` cho endpoint `/api/v1/ai-interview/transcribe` của client khác |
| Countdown theo `maxAnswerSeconds` + tự nộp khi hết giờ | Chấm điểm/giới hạn thời gian ở phía Python avatar service |
| Tắt STT phía FE khi `sttEnabled=false` | Thay thế Web Speech API bằng STT server-side |
| Notification toggles: **chỉ lưu** (giữ nguyên hành vi cũ) | Job gửi email/nhắc lịch theo notification toggles |
| `/admin/rubrics`, `/admin/analytics`: **vẫn static** | Làm dữ liệu thật cho 2 trang này |

---

## 3. Căn cứ kiểm chứng trong code (trước khi sửa)

| Chủ đề | Thực tế trên `dev` | Hệ quả |
|---|---|---|
| Settings API | `GET/PUT /api/v1/admin/settings`, `@PreAuthorize hasRole('ADMIN')`, validate per-key, lỗi 422 all-or-nothing | Giữ nguyên hợp đồng, chỉ mở rộng |
| Catalog khóa | `SettingDefinition`: 14 khóa (4 general + 4 notification + 6 ai) | `promptConfig` là TEXT ≤ 2000 |
| `defaultQuestionCount` | `SettingType.INT`, validate **3..15** | Cần kẹp theo trần gói khi áp dụng |
| `maxAnswerSeconds` | ENUM `120/180/300`, mặc định 180 | FE countdown theo giá trị này |
| `evaluatorModel` | ENUM `SMART_EVALUATOR_V2_5 / DEEPSEEK_FAST_ENGINE / GPT4O_ENTERPRISE` | Phải map sang model gọi thật |
| Lưu settings | Mặc định **lazy**: chỉ ghi row khi admin PUT khác mặc định | GET lần đầu không sinh row rác |
| Gói phỏng vấn | `InterviewPlan`: FREE 5 câu/3 phiên, NORMAL 15/5, ADVANCED 20/10 | Trần gói là giới hạn cứng |
| Phiên phỏng vấn | `StartInterviewRequest.questionCount` trước đây bắt buộc > 0 | Đổi default 0 = dùng mặc định admin |
| AI runtime | Mọi lời gọi completion/transcribe phía Java đi qua `AiExecutionTemplate` | Chỉ cần sửa 1 chỗ để áp prompt/model |
| Log AI | `ai_usage_log` mỗi attempt 1 dòng, có `requestId`, `outcome`, `durationMs`, token | Nguồn số thật cho health card |
| Migration | Flyway bật (`ddl-auto: validate`), phiên bản mới nhất `V2026120601` | Thêm `V2026120602` |
| `system_settings.setting_value` | `TEXT` (65 535 bytes) | Logo 2MB base64 (~2.7MB) **không lưu được** ⇒ phải `MEDIUMTEXT` |

---

## 4. User stories & Acceptance Criteria

### US-1 — Logo hệ thống thật (P0)

**Vai trò:** Quản trị viên. **Mục tiêu:** tải lên/xóa logo thật và thấy ngay trong trang cấu hình. **Giá trị:** hết ảnh demo, thương hiệu do admin kiểm soát.

**AC-LOGO-01** — *Given* admin đang mở `/admin/settings`, *When* trang tải xong, *Then* ô logo hiển thị ảnh lấy từ `GET /api/v1/admin/settings/logo`; nếu chưa cấu hình (`logoUrl = null`) thì hiện icon mặc định, không hiện ảnh demo.

**AC-LOGO-02** — *Given* admin chọn file PNG/JPEG/WEBP/SVG ≤ 2MB, *When* upload thành công, *Then* FE gửi data URL tới `PUT /api/v1/admin/settings/logo`, BE lưu vào `system_settings` khóa `general.logoUrl`, trả `logoUrl` + `updatedAt` + `updatedBy`; ảnh preview đổi ngay.

**AC-LOGO-03** — *Given* file sai định dạng hoặc > 2MB, *When* admin chọn, *Then* FE chặn trước khi gọi API và hiện lỗi tiếng Việt; nếu vẫn gọi thẳng API, BE trả **422** với `detail.logoUrl`.

**AC-LOGO-04** — *Given* đã có logo, *When* admin bấm Xóa và gọi `DELETE /api/v1/admin/settings/logo`, *Then* row `general.logoUrl` bị xóa, `GET` trả `logoUrl = null`, giao diện về icon mặc định.

**AC-LOGO-05** — *Given* mỗi lần upload/xóa logo, *Then* ghi 1 dòng `admin_audit_log` (`UPDATE_SETTINGS`) và logo **không** nằm trong payload `GET /admin/settings` chính (tránh tải chuỗi base64 nhiều MB mỗi lần mở trang).

**AC-LOGO-06** — *Given* DB đang là MySQL, *When* chạy migration `V2026120602`, *Then* `system_settings.setting_value` là `MEDIUMTEXT` và ứng dụng khởi động qua được `ddl-auto: validate`.

### US-2 — Thẻ "Hạ tầng kết nối AI" dùng dữ liệu thật (P0)

**AC-HEALTH-01** — *Given* admin mở trang, *When* `GET /api/v1/admin/settings/ai-health` thành công, *Then* thẻ hiển thị: provider + model, trạng thái API key, số request 24h, số thành công, độ trễ trung bình, token vào/ra, số lỗi, pool DB (active/total) và thời điểm cập nhật.

**AC-HEALTH-02** — *Given* chưa có attempt AI nào trong 24h, *Then* `requestCount24h = 0`, `avgLatencyMs24h = null`, UI hiện `—` thay vì chia cho 0 hoặc số bịa.

**AC-HEALTH-03** — *Given* provider chưa có API key, *Then* `providerConfigured = false` và thanh trạng thái chuyển màu lỗi, có chữ "Thiếu API key".

**AC-HEALTH-04** — *Given* không phải ADMIN, *When* gọi `/settings/logo`, `/settings/ai-health`, *Then* nhận **401** (anonymous) hoặc **403** (STAFF).

**AC-HEALTH-05** — *Given* endpoint health lỗi mạng, *When* trang tải, *Then* phần cấu hình vẫn hiển thị bình thường và thẻ health hiện thông báo lỗi riêng (không làm hỏng cả trang).

### US-3 — Prompt AI & phiên bản thật (P0)

**AC-PROMPT-01** — *Given* admin nhập prompt ≤ 2000 ký tự, *When* Lưu, *Then* giá trị được lưu vào `ai.promptConfig`; vượt 2000 ký tự ⇒ **422** và không ghi một phần.

**AC-PROMPT-02** — *Given* `ai.promptConfig` có nội dung, *When* bất kỳ lời gọi completion nào phía Java chạy, *Then* nội dung được **nối thêm** vào cuối system prompt dưới dạng "Hướng dẫn bổ sung từ quản trị viên: …", **không ghi đè** system prompt nghiệp vụ của feature.

**AC-PROMPT-03** — *Given* `ai.promptConfig` rỗng, *Then* system prompt giữ nguyên 100% (không thêm khoảng trắng/khối rỗng).

**AC-VERSION-01** — *Given* biến `APP_VERSION` (mặc định `2.5.4`), *Then* `GET /admin/settings` trả `meta.version` tương ứng và chip trên UI hiển thị `v{version}` **không còn nhãn `(demo)`**.

### US-4 — Áp tham số AI Interview vào luồng thật (P0)

**AC-RUNTIME-01 (bật/tắt)** — *Given* admin đặt `ai.interviewEnabled = false`, *When* ứng viên gọi `POST /api/v1/mock-interviews`, *Then* BE trả **503** (`AI_FEATURE_DISABLED`, `featureCode=AI_INTERVIEW`) **trước khi** chạm DB/AI, không tạo phiên treo. *Given* bật lại, *Then* tạo phiên bình thường.

**AC-RUNTIME-02 (config cho FE)** — *Given* ứng viên ROLE_USER, *When* gọi `GET /api/v1/mock-interviews/config`, *Then* nhận `{interviewEnabled, defaultQuestionCount, maxAnswerSeconds, sttEnabled}`; trong đó `defaultQuestionCount` đã **kẹp theo trần gói** của chính ứng viên.

**AC-RUNTIME-03 (số câu mặc định)** — *Given* client gửi `questionCount = 0` (hoặc bỏ trống), *When* mở phiên, *Then* BE dùng `ai.defaultQuestionCount` nhưng không vượt `InterviewPlan.maxQuestionsPerSession`; phiên lưu đúng số câu đã kẹp, sinh đúng số câu hỏi, và với phiên AVATAR lấy câu nền từ bank thì số câu nền cũng bị kẹp cùng giới hạn (không lệch `questionCount`).

**AC-RUNTIME-04 (số câu tường minh)** — *Given* client gửi `questionCount > 0`, *When* vượt trần gói, *Then* **400** như cũ; khi hợp lệ thì dùng đúng giá trị client.

**AC-RUNTIME-05 (thời gian trả lời)** — *Given* `ai.maxAnswerSeconds`, *Then* `InterviewSessionResponse` của mọi call site (start/result/my sessions) trả kèm `maxAnswerSeconds`; FE phòng AVATAR đếm ngược `Còn mm:ss`, tự nộp câu đang gõ khi hết giờ và không tự nộp lặp lại khi lỗi mạng.

**AC-RUNTIME-06 (chặn thời gian giả)** — *Given* client gửi `durationSec` lớn hơn `maxAnswerSeconds`, *When* lưu câu trả lời, *Then* BE kẹp về `maxAnswerSeconds` (và không nhận số âm).

**AC-RUNTIME-07 (STT)** — *Given* `ai.sttEnabled = false`, *Then* FE không tự mở micro, hiện ô nhập văn bản với lời nhắn "STT đang tắt theo cấu hình", và trang danh sách ghi rõ sẽ gõ câu trả lời. *Given* bật lại, *Then* hành vi voice-first như cũ.

**AC-RUNTIME-08 (cache)** — *Given* admin lưu settings, *When* phiên kế tiếp mở, *Then* tham số mới có hiệu lực ngay (cache runtime bị xóa sau khi lưu); ngoài ra cache tự hết hạn sau 30 giây nếu có thay đổi từ nguồn khác.

**AC-RUNTIME-09 (evaluator model)** — *Given* `ai.evaluatorModel`:
- `SMART_EVALUATOR_V2_5` ⇒ giữ model cấu hình của feature;
- `DEEPSEEK_FAST_ENGINE` ⇒ dùng `ai.model` cho feature chấm điểm;
- `GPT4O_ENTERPRISE` ⇒ dùng `gpt-4o` **chỉ khi** provider của feature là `openai`;
- chỉ áp cho `AI_INTERVIEW_EVALUATE` và `STUDY_EVAL_ANSWER`; các feature khác giữ model DB.
*Then* model thực tế gọi và model ghi trong `ai_usage_log` phải khớp nhau.

**AC-RUNTIME-10 (không hồi quy)** — *Given* các luồng CV/JD/study/free-interview, *When* admin không đổi gì, *Then* hành vi và model giữ nguyên như trước.

---

## 5. Hợp đồng API (as-built)

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/v1/admin/settings` | ADMIN | 14 khóa + `meta.{lastUpdatedAt,lastUpdatedBy,version}` |
| PUT | `/api/v1/admin/settings` | ADMIN | Partial, per-key validate, 422 all-or-nothing, xóa cache runtime khi ghi |
| GET | `/api/v1/admin/settings/logo` | ADMIN | `{logoUrl, updatedAt, updatedBy}` |
| PUT | `/api/v1/admin/settings/logo` | ADMIN | `{logoUrl}` data URL PNG/JPG/WEBP/SVG ≤ 2MB |
| DELETE | `/api/v1/admin/settings/logo` | ADMIN | Xóa row `general.logoUrl` |
| GET | `/api/v1/admin/settings/ai-health` | ADMIN | Số liệu 24h + Hikari pool + trạng thái runtime |
| GET | `/api/v1/mock-interviews/config` | USER | Tham số runtime đã kẹp theo gói |
| POST | `/api/v1/mock-interviews` | USER | 503 khi AI Interview bị tắt; `questionCount = 0` ⇒ mặc định admin |

Mã lỗi: `SettingsValidationException` ⇒ **422** với `detail["nhóm.key"]`; `AiFeatureDisabledException` ⇒ **503** với `detail.code`.

---

## 6. Dữ liệu & migration

- `V2026120602__admin_settings_logo_and_runtime.sql`: `ALTER TABLE system_settings MODIFY COLUMN setting_value MEDIUMTEXT NULL;`
- Logo dùng chung bảng `system_settings`, khóa `general.logoUrl`, **không** thêm cột/bảng mới.
- Không seed dữ liệu; mặc định vẫn lazy như spec 007.
- `app.version` thêm vào `application.yml` (`${APP_VERSION:2.5.4}`).

---

## 7. Kịch bản kiểm thử & bằng chứng

| Lớp | Nội dung | Kết quả |
|---|---|---|
| Unit BE | `MockInterviewServiceImplTest`: gate 503, default câu theo admin, kẹp config theo gói, kẹp câu nền AVATAR | PASS |
| Unit BE | `AiExecutionTemplateTest`: nối prompt, GPT4O → `gpt-4o` ở request + usage log | PASS |
| Integration BE | `AdminSettingsIntegrationTest` (Testcontainers MySQL 8.0 + Flyway): 7 AC gốc + 4 test mới logo/health/access-control | PASS (11/11) |
| Compile BE | `mvn test` targeted | PASS |
| Type-check FE | `npx tsc --noEmit` | PASS |
| Build FE | `npm run build` | PASS (chỉ warning có sẵn) |

**Lưu ý kiểm thử thủ công còn lại (đề nghị người dùng chạy khi review):**
1. Upload logo thật trên trình duyệt, xem preview và xóa.
2. Tắt `ai.interviewEnabled` rồi thử mở phiên ⇒ thấy banner + nút bị chặn.
3. Đổi `maxAnswerSeconds` sang 120 ⇒ phòng AVATAR đếm ngược 2:00 và tự nộp.
4. Tắt `ai.sttEnabled` ⇒ micro không tự mở, có ô nhập văn bản.
5. Nhập prompt, mở một phiên chấm điểm, kiểm tra log AI có nối prompt (hoặc xem `ai_usage_log` model khi đổi evaluator).

---

## 8. Giả định & giới hạn đã biết

1. **Notification toggles chỉ lưu**: chưa có consumer gửi email/nhắc lịch; đúng phạm vi đã chốt, không phải lỗi của đợt này.
2. **`/admin/rubrics` và `/admin/analytics` vẫn static** — ngoài phạm vi.
3. **Logo chưa hiển thị ngoài trang settings** vì chưa có endpoint public; muốn áp ra header cần thêm `GET /api/v1/public/config` (đợt sau).
4. **Python avatar service (`app/llm.py`)** không nhận `promptConfig` của admin; prompt chỉ áp cho lời gọi AI phía Java.
5. **STT server-side**: `POST /api/v1/ai-interview/transcribe` vẫn theo `ai_feature_config` riêng, chưa bị gate bởi `ai.sttEnabled` (FE hiện dùng Web Speech API nên toggle có hiệu lực ở luồng chính).
6. `durationSec` bị kẹp theo `maxAnswerSeconds` là **chặn phía server**; thời gian thực tế vẫn phụ thuộc đồng hồ client.
