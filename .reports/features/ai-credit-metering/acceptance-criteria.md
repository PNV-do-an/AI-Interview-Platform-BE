# Metering & Credit cho mọi chức năng AI (AI Credit Framework) — Đặc tả nghiệp vụ

- Trạng thái: **Draft — chờ duyệt**
- Nhánh: `feature/ai-credit-metering` (tách từ `dev`)
- Ngày: 2026-12-02
- Nguồn: yêu cầu gốc của người dùng (Phase 0) + phân tích BA trên mã nguồn nhánh `dev`

## 0.0 Đính chính so với bản recon ở Phase 0 (đã xác minh lại trên `dev`)

Ba điểm dưới đây **khác** với thông tin trình bày ở Phase 0 (lúc đó đang đứng trên nhánh `fix/jd-publish-hardening`). Đã đọc lại code trên `dev` và xác nhận:

| # | Phase 0 nói | Thực tế trên `dev` (đã xác minh) |
|---|---|---|
| 1 | "Không tồn tại code/bảng credit nào" | **Sai**. Đã có subsystem credit legacy: `service/payment/AiCreditService` + `AiCreditServiceImpl`, entity `AiCreditLedger` / `AiCreditPackage` / `AiCreditUsage`, repository tương ứng, controller `/api/v1/ai-credits/{balance,packages,purchase,use}`. Trừ **1 credit phẳng**, không idempotent, không khoá dòng. |
| 2 | "6 call site AI" | **Sai**. Có **8** call site: thêm `service/ai/FreeInterviewAssistantService` (sinh câu hỏi, chấm điểm, `transcribeAudio`) và `transcribeAudio` **có** caller thật (`POST /api/v1/ai-interview/transcribe`). |
| 3 | "Migration V1..V16, slot kế tiếp V17, có V13 baseline" | **Sai trên `dev`**. Chỉ có **V1..V11** (`V11__payos_wallet_tx_type.sql`); `spring.flyway.enabled=false`, `hibernate.ddl-auto=update`. Script mới nên đặt **V12** và chạy tay. |

Ngoài ra đã có sẵn hạ tầng ví VND (`wallets`, `wallet_transactions` với `idempotency_key` unique và `findByUserForUpdate`) — dùng làm **pattern tham chiếu**, không phải đối tượng sửa.

---

## Tóm tắt

- Mục tiêu: mọi lời gọi AI phía Java đi qua **một khung chạy chung duy nhất** để biết *ai dùng, chức năng nào, tốn bao nhiêu token, trừ bao nhiêu credit*, và **thêm chức năng AI mới chỉ cần thêm cấu hình + nghiệp vụ riêng, không sửa khung**.
- Mô hình tiền: **giữ chỗ theo chi phí ước tính TỐI ĐA → gọi AI → tính lại theo token thật → trừ đúng 1 lần cho cả request → hoàn phần giữ chỗ dư**; lỗi/timeout/hết lượt retry ⇒ **hoàn 100%**, không trừ.
- Số dư và mọi bút toán là **số nguyên**, trừ credit **nguyên tử** (khoá dòng), **không bao giờ âm**, **1 requestId chỉ settle 1 lần**, reservation treo có **TTL + job đối soát**; **không giữ DB connection trong lúc chờ AI**.
- Triển khai an toàn: **shadow mode** (chỉ ghi "đáng lẽ trừ") → chuyển từng call site → **công tắc bật trừ thật theo từng feature** → chặn gọi tắt provider.
- Phải xử lý legacy: hệ thống credit cũ đang bị **dead code** ở luồng AI (`useCredit` không được gọi ở bất kỳ luồng AI nào) nhưng vẫn mở endpoint cho user ⇒ cần deprecate, migrate dữ liệu, không phá hợp đồng `/balance`.

### Trong phạm vi / Ngoài phạm vi

| Trong phạm vi (đợt này) | Ngoài phạm vi (đợt này) |
|---|---|
| Tầng Java/Spring Boot: khung chung, credit service, price service, provider gateway, request context (requestId/userId), feature config, shadow mode, công tắc theo feature | `app/llm.py` (Python avatar interview) — **đường gọi lọt đã biết**, chỉ ghi nhận + AC phát hiện lọt về sau |
| Bảng dữ liệu: balance + ledger + reservation, pricing, feature config, usage log; migration SQL (chạy tay); **API admin sửa giá + feature config (đã bổ sung theo yêu cầu người dùng)** | Hoàn/cộng credit thủ công, UI admin (frontend) |
| Chuyển **8 call site** hiện có sang khung chung | Streaming metering (backend Java hiện không có streaming) |
| Admin **read-only**: số dư, usage, lịch sử giao dịch, đối soát | TTS, cover letter/generated CV nếu không gọi AI |
| Rate limit theo user (+ giữ/thay daily quota hiện có), log có cấu trúc, job đối soát | Sửa luồng nghiệp vụ AI (thay prompt nội dung, đổi schema output của từng chức năng) |
| Sửa `OpenAiClient` trả `usage` + bỏ retry ẩn | Bỏ hẳn legacy `/api/v1/ai-credits/use` (chỉ deprecate — xem Q-m) |

---

## 1. Căn cứ kiểm chứng trong code và giả định

### 1.1 Đã ĐỌC ĐƯỢC trong code

| Chủ đề | Thực tế trong code | Ảnh hưởng tới đặc tả |
|---|---|---|
| Credit legacy | `AiCreditLedger` (`amount Integer` có dấu, `balanceAfter`, **không** có idempotency/requestId), `AiCreditPackage`, `AiCreditUsage` (unique `(user_id, usage_date)`, `dailyLimit` mặc định 20), `AiCreditService.useCredit()` trừ **1 credit phẳng**, controller `/api/v1/ai-credits/*` | Cần story MIG: mở rộng/thay legacy, migrate dữ liệu, giữ hợp đồng response FE. `getBalance()` = `SUM(amount)` **không khoá** ⇒ race + âm credit. `useCredit` **không được gọi ở luồng AI nào** ⇒ hiện **không gating gì cả** |
| Ví VND | `wallets` (`available_balance`, `pending_balance`, `escrow_balance`, VND), `wallet_transactions` (`idempotency_key` **unique**, `balanceAfter`, `referenceType/referenceId`), `WalletRepository.findByUserForUpdate` (PESSIMISTIC_WRITE), `WalletTxType` có `AI_CREDIT_PURCHASE`, `AI_CREDIT_USAGE` | Tái dùng **pattern** khoá dòng + idempotency key; `purchasePackage` đã `walletService.debitAvailable` ⇒ chốt quan hệ credit ↔ VND |
| `OpenAiClient` bỏ `usage` | `extractContent()` chỉ đọc `choices[0].message.content`; `extractGeminiText()` bỏ `usageMetadata`; không chỗ nào đọc `prompt_tokens`/`completion_tokens` | Thiếu usage ⇒ **không thể** tính tiền ⇒ fail-closed |
| Retry ẩn trong `OpenAiClient` | `MAX_ATTEMPTS=2` (`parseCv`, `chatJson`, `extractRequiredSkills`), `callGemini` retry 3 lần khi 503 kèm `Thread.sleep`; `chatJson` retry **y nguyên prompt** | Xung đột với retry-theo-config + "gọi lại kèm thông báo lỗi" |
| Không có `system` message | Chỉ 1 user message; luôn `response_format=json_object`; `max_tokens`/`temperature` từ `AIConfig` global (`ai.*`) | FEATURE-CFG: system prompt + max token + số lần thử theo feature phải nằm ở DB |
| 8 call site | (1) `CvServiceImpl.uploadCv` → `parseCv`; (2) `CvServiceImpl.parseCvText` → `parseCv`; (3) `AdminPositionServiceImpl.extractSkills` → `extractRequiredSkills` (từ `POST /admin/positions/extract-skills`, **và ngầm** khi create/update position có `jdText` mà thiếu `skills`); (4) `AIQuestionServiceImpl.generateQuestions` → `chatJson` (qua `QuestionPoolServiceImpl.acquire` ← `StudyProgramServiceImpl.generateProgram`); (5) `AIQuestionServiceImpl.evaluateAnswer` → `chatJsonEval` (từ `POST /study/topics/{id}/answer`); (6) `FreeInterviewAssistantService.generateQuestion` → `chatJson`; (7) `FreeInterviewAssistantService.evaluate` → `chatJson`; (8) `FreeInterviewAssistantService.transcribe` → `transcribeAudio` (`POST /api/v1/ai-interview/transcribe`) | Transcribe cần đơn giá riêng theo **giây audio** (Whisper), không dùng token |
| Migration | `src/main/resources/db/migration/` có **V1..V11**; `spring.flyway.enabled=false`; `hibernate.ddl-auto=update` | Bảng mới do entity sinh; file SQL đặt **V12** và ghi rõ "chạy tay" — **không** phụ thuộc Flyway |
| Request context | Chưa có requestId; **có** pattern request attribute: `JwtFilter` set `SESSION_ID_ATTRIBUTE`; `userId` lấy từ `SecurityContextHolder` (`SecurityUtils.getCurrentUser`) | Sinh requestId ở filter cùng chỗ |
| Quy ước lỗi | `GlobalExceptionHandler`: `AIServiceException`→**502**, `BadRequestException`→**400**, `ResourceNotFoundException`→**404**, `ForbiddenException`→**403**, `AccessDenied`→401/403, `RuntimeException`→**500**; body `ErrorModel{status,message,path,timestamp,detail}` (**không có field code riêng**) | Thiếu credit hiện trả **400** (legacy). Cần thêm handler **402** & **429**; mã lỗi ổn định đặt trong `detail.code` |
| Phân quyền admin | `JwtSecurityConfig`: `/api/v1/admin/**` = `hasRole("ADMIN")` (trừ `/admin/jobs/moderation/**` = ADMIN+STAFF); `@EnableMethodSecurity` | Endpoint admin đọc credit: `@PreAuthorize("hasRole('ADMIN')")`; STAFF ⇒ 403 |
| `AiCreditUsage` | Đã có unique `(user_id, usage_date)` + `dailyLimit` = 20 | Có sẵn chỗ cho quota ngày; nhưng find-then-save (không nguyên tử) |
| Rate limiter | Không có Bucket4j/Resilience4j/Redis trong `pom.xml`; chỉ có helper retry ở `TopCvImportServiceImpl` | Rate limit phải in-memory hoặc đếm DB |
| AI chạy **trong transaction** | `CvServiceImpl.uploadCv` (`@Transactional`), `CvServiceImpl.parseCvText`, `StudyProgramServiceImpl.generateProgram` (`@Transactional`, gọi AI trong **vòng lặp topic**), `AdminPositionServiceImpl.create/updatePosition` | Vi phạm "không giữ connection khi chờ AI" ⇒ phải tách tx |
| Một request gọi AI nhiều lần | `QuestionPoolServiceImpl.acquire` sinh **batch 20 câu** (`refillBatch=20`, `ceiling=200`); `generateProgram` lặp tới `max-topics-per-program=10` | Phải chốt: user trả cho phần **đã dùng** hay toàn bộ batch (Q-e/Q-g) |
| `app/llm.py` | `OpenAICompatibleGenerator` gọi trực tiếp `{base_url}/chat/completions` bằng `urllib`, có `TemplateGenerator` fallback | **Bypass đã biết**; AC-BYPASS |

### 1.2 Chỉ là GIẢ ĐỊNH (chưa kiểm chứng)

- Deployment **một instance** (Render) ⇒ rate limit in-memory tạm chấp nhận; scale >1 instance thì hạn mức nhân lên (R-04).
- Gói credit được mua **bằng số dư ví VND** (`purchasePackage`), chưa có luồng mua credit trực tiếp qua payOS.
- Frontend hiện chỉ đọc `balance` + `todayUsage` từ `/api/v1/ai-credits/balance` ⇒ đổi đơn vị sẽ phá FE nếu không giữ field cũ (Q-c).
- Không có job nào đang đối soát `ai_credit_*`; pattern đối soát định kỳ **đã có** ở `PayosServiceImpl.reconcilePendingPayments` và `EscrowServiceImpl.releaseDueEscrows` (`@Scheduled`).
- Provider thật trong test = mock/WireMock; test tích hợp với OpenAI/Gemini thật không bắt buộc.

---

## 2. Epic & mục tiêu đo lường

**Epic: AI-Usage Metering & Credit Framework**

> Là **chủ nền tảng**, tôi muốn **mọi lời gọi AI phía Java đều được đo và tính tiền theo mức sử dụng thật**, để **không chức năng AI nào bị dùng miễn phí, không user nào bị trừ sai/trừ trùng, và thêm chức năng AI mới không phải sửa khung chung**.

| # | Chỉ số | Ngưỡng đạt |
|---|---|---|
| SC-1 | Tỷ lệ lời gọi AI đi qua khung chung (phía Java) | 8/8 = 100% |
| SC-2 | Chênh lệch `SUM(credit đã trừ)` vs `SUM(cost thật quy đổi)` theo feature | ≤ 1% sau 7 ngày ENFORCE |
| SC-3 | Số giao dịch trừ trùng (cùng requestId settle >1 lần) | 0 |
| SC-4 | Số dư âm phát sinh | 0 (kể cả bắn 100 request đồng thời) |
| SC-5 | Reservation treo quá TTL chưa xử lý | 0 sau mỗi vòng job (chu kỳ ≤ 10 phút) |
| SC-6 | Tỷ lệ request AI có log đầy đủ `requestId`+`userId` | 100% |

---

## 3. User stories & Acceptance Criteria

### US-01 — Kiểm kê & cổng AI duy nhất (P0)

**Vai trò:** Kỹ sư nền tảng · **Mục tiêu:** mọi lời gọi AI phía Java chỉ đi qua một cổng · **Giá trị:** không còn đường nào "lọt" không đo được tiền.

**AC-MIG-01** — *Given* mã nguồn Java hiện tại, *When* chạy kiểm tra kiến trúc trong CI, *Then* chỉ có **đúng 1** class gọi HTTP tới các path provider (`/chat/completions`, `:generateContent`, `/audio/transcriptions`), và class mới nào gọi trực tiếp làm **CI fail** (allowlist: `service/infra/OpenAiClient.java`; bypass đã biết: `app/llm.py`).

**AC-MIG-02** — *Given* tài liệu inventory trong repo, *When* đối chiếu với code, *Then* có **đúng 8 dòng** tương ứng 8 call site ở mục 1.1, mỗi dòng có: endpoint HTTP, feature code, `chargeable`, đơn giá áp dụng, trạng thái `MIGRATED / SHADOW / PENDING`.

**AC-MIG-03** — *Given* app khởi động lần đầu trên DB trống, *When* khởi động lại 2 lần, *Then* `ai_feature_config` có **đúng 8 dòng** seed (idempotent, không nhân đôi): `SCAN_CV_UPLOAD`, `SCAN_CV_TEXT`, `EXTRACT_JD_SKILLS`, `STUDY_GENERATE_QUESTIONS`, `STUDY_EVAL_ANSWER`, `AI_INTERVIEW_QUESTION`, `AI_INTERVIEW_EVALUATE`, `AI_INTERVIEW_TRANSCRIBE`.

**AC-MIG-04** — *Given* một service nghiệp vụ (`CvServiceImpl`, `AIQuestionServiceImpl`, `FreeInterviewAssistantService`), *When* nó gọi AI, *Then* nó **không** inject `OpenAiClient` mà gọi qua khung chung; test kiến trúc khẳng định không class nào trong `service/**` (trừ `service/infra/**`, `service/ai/credit/**`) tham chiếu `OpenAiClient`.

**AC-MIG-05** — *Given* legacy `AiCreditService.getBalance()` tính `SUM(amount)` không khoá và `useCredit()` trừ 1 credit phẳng, *When* feature được bật ENFORCE, *Then* legacy `useCredit` **không còn được dùng trong bất kỳ luồng AI nào** (chỉ còn `/api/v1/ai-credits/use` ở trạng thái deprecated — chốt ở Q-m), và các method đọc (`getBalance`, `getTodayUsage`) trả dữ liệu từ sổ mới.

**AC-MIG-06** — *Given* dữ liệu cũ trong `ai_credit_ledger` (`amount` là credit nguyên), *When* chạy migration, *Then* mỗi dòng cũ sinh 1 dòng ở sổ mới với `amount_micro = amount × 1_000_000`, `balanceAfter` khớp tổng luỹ kế, và tổng số dư **trước = sau** (test trên ≥ 1 user có ≥ 5 giao dịch).

### US-02 — Phát hiện & quản lý đường gọi lọt (P1)

**Vai trò:** Kỹ sư nền tảng/vận hành · **Mục tiêu:** biết ngay khi có lời gọi AI mới không qua khung · **Giá trị:** chặn "dùng miễn phí" về sau.

**AC-BYPASS-01** — *Given* service Python `app/llm.py` gọi provider trực tiếp, *When* xem tài liệu vận hành, *Then* có mục **Known bypass** nêu: file, provider, ước tính lưu lượng, chủ sở hữu, lý do out-of-scope; mục này **bắt buộc** xuất hiện trong báo cáo đối soát tháng.

**AC-BYPASS-02** — *Given* một PR thêm chuỗi `api.openai.com`, `generativelanguage`, `/chat/completions`, `anthropic` hoặc `x-goog-api-key` vào file ngoài allowlist, *When* CI chạy, *Then* pipeline **fail** kèm thông báo "AI call must go through AiProviderGateway".

**AC-BYPASS-03** — *Given* cần đưa call site mới vào hệ thống, *When* dev thêm chức năng, *Then* checklist PR bắt buộc có: dòng `ai_feature_config` + dòng `ai_price` (nếu model mới) + 1 test metering; thiếu 1 trong 3 ⇒ reviewer từ chối.

**AC-BYPASS-04** — *Given* ngưỡng cảnh báo chi phí, *When* tổng `cost thật`/ngày của các nguồn **không** có `requestId` (đo được qua gateway) > 0, *Then* ghi log `ERROR ai.bypass.suspected` (không chặn request).

### US-03 — Danh mục chức năng & cấu hình theo feature (P0)

**Vai trò:** Admin/DevOps · **Mục tiêu:** server quyết định feature/model/prompt/giới hạn · **Giá trị:** bảo mật + thêm feature không sửa khung.

**AC-FEATURE-CFG-01** — *Given* endpoint chức năng (ví dụ `POST /api/v1/cv/upload`), *When* client gửi thêm field `feature`, `model`, `systemPrompt`, `maxTokens` trong body/query, *Then* các field này **bị bỏ qua hoàn toàn**, cấu hình lấy từ `ai_feature_config`, log có `WARN ai.client_supplied_config_ignored`; bút toán ghi `provider`/`model` = giá trị cấu hình server.

**AC-FEATURE-CFG-02** — *Given* 1 dòng `ai_feature_config`, *Then* tối thiểu có: `feature_code` (PK), `provider`, `model`, `system_prompt`, `max_output_tokens`, `max_attempts`, `chargeable` (bool), `billing_mode` (`OFF|SHADOW|ENFORCE`), `enabled` (bool), `price_key`, `config_version`, `updated_at`.

**AC-FEATURE-CFG-03** — *Given* feature có `enabled=false`, *When* user gọi endpoint tương ứng, *Then* trả **503** `detail.code=FEATURE_DISABLED`, **không** gọi AI (provider call count = 0), **không** có bút toán.

**AC-FEATURE-CFG-04** — *Given* `max_attempts=1`, *When* AI trả kết quả sai schema, *Then* số lần gọi provider = **1** và request thất bại (không retry); *Given* `max_attempts=3`, *Then* tối đa **3** lần gọi, lần 2/3 **phải kèm thông báo lỗi cụ thể** trong prompt (AC-METERING-06).

**AC-FEATURE-CFG-05** — *Given* admin sửa `model` hoặc `max_attempts` trong DB, *When* không restart app, *Then* request kế tiếp (sau tối đa **60 giây**) dùng giá trị mới; request đang chạy giữ snapshot cũ.

**AC-FEATURE-CFG-06** — *Given* feature `EXTRACT_JD_SKILLS` (admin-only), *Then* `chargeable=false`; khi admin dùng, request vẫn **200**, `ai_usage_log` ghi `charged_micro=0` và `cost_micro` = chi phí thật; **không** có bút toán trừ, **không** chặn khi số dư = 0.

**AC-FEATURE-CFG-07** — *Given* system prompt của feature, *When* trả response hoặc ghi log INFO, *Then* nội dung system prompt **không** xuất hiện (chỉ `prompt_hash` SHA-256 và `system_prompt_version`).

### US-04 — Bảng giá & snapshot đơn giá (P0)

**Vai trò:** Admin tài chính · **Mục tiêu:** tính đúng tiền theo token/giây với đơn giá tại thời điểm giao dịch · **Giá trị:** đổi giá không làm lệch dữ liệu cũ.

**AC-PRICING-01** — *Given* bảng `ai_price`, *Then* có unique `(provider, model, unit, effective_from)`; `unit ∈ {TEXT_INPUT, TEXT_OUTPUT, AUDIO_SECOND, FIXED_REQUEST}`; `price_micro_per_unit` là **BIGINT** (micro-credit nguyên).

**AC-PRICING-02** — *Given* đơn giá mẫu (chờ chốt Q-c): `gpt-4o-mini` `TEXT_INPUT=150 µc/token`, `TEXT_OUTPUT=600 µc/token`; *When* request dùng `prompt_tokens=3.000`, `completion_tokens=1.000`, *Then* `cost_micro = 3.000×150 + 1.000×600 = 1.050.000 µc` (sai số 0).

**AC-PRICING-03** — *Given* giao dịch đã settle với giá cũ, *When* admin thêm giá mới `TEXT_OUTPUT=900 µc/token`, *Then* đọc lại giao dịch cũ vẫn hiển thị `600` (snapshot `price_snapshot` JSON: đơn giá + `price_id` + `effective_from`), request mới tính 900.

**AC-PRICING-04** — *Given* feature **không phải AI nhưng trừ credit giá cố định** (`unit=FIXED_REQUEST`, ví dụ export báo cáo `1.500.000 µc`), *When* user gọi, *Then* trừ đúng `1.500.000 µc` bất kể thời gian xử lý; không cần `usage`.

**AC-PRICING-05** — *Given* không có dòng giá hiệu lực cho `(provider, model, unit)`, *When* request bắt đầu, *Then* **fail closed**: **503** `detail.code=PRICE_NOT_CONFIGURED`, **không** gọi AI (call count = 0), **không** giữ chỗ.

**AC-PRICING-06** — *Given* bảng giá được cache, *When* thêm/sửa giá, *Then* hiệu lực ≤ **60 giây** hoặc có invalidate rõ ràng.

**AC-PRICING-07** — *Given* chức năng audio (`TRANSCRIBE`), *When* file dài 30 giây, *Then* tính `30 × 100.000 = 3.000.000 µc` theo `AUDIO_SECOND`; nếu provider **không** trả duration thì dùng ước tính và đánh dấu `usage_estimated=true` (Q-l).

### US-05 — Số dư & sổ cái credit (P0)

**Vai trò:** Người dùng cuối + Admin · **Mục tiêu:** số dư chính xác, nguyên tử · **Giá trị:** không trừ sai, không âm, đối soát được.

**AC-BALANCE-01** — *Given* user chưa có giao dịch, *When* gọi `GET /api/v1/ai-credits/balance`, *Then* **200**, `data.balance = 0`, `data.balanceMicro = 0`, `data.todayUsage = 0` (giữ field cũ để FE không vỡ), không 404.

**AC-BALANCE-02** — *Given* 100 request đồng thời của **cùng user**, mỗi request cần giữ chỗ `X` µc, tổng cần > số dư, *When* chạy song song, *Then* số request được giữ chỗ = `floor(balance / X)`, `balance` cuối **≥ 0**, không dòng ledger nào lệch `balanceAfter`.

**AC-BALANCE-03** — *Given* mọi mutation số dư, *When* thực thi, *Then* chạy trong **1 transaction ngắn** có khoá bi quan trên dòng số dư của user (`SELECT … FOR UPDATE`, pattern `WalletRepository.findByUserForUpdate`); test 2 thread: `balanceAfter` dòng sau = `balanceAfter` dòng trước + `amount` dòng sau.

**AC-BALANCE-04** — *Given* toàn bộ ledger của 1 user, *When* cộng dồn `SUM(amount_micro)`, *Then* bằng `balance` hiện tại; `balanceAfter` dòng mới nhất = `balance`.

**AC-BALANCE-05** — *Given* admin đã đăng nhập, *When* gọi `GET /api/v1/admin/ai-credits/users/{userId}`, *Then* **200** gồm `balanceMicro`, `totalChargedMicro7d/30d`, `lastRequestAt`; *Given* role `STAFF`, *Then* **403**; chưa đăng nhập → **401**.

**AC-BALANCE-06** — *Given* user gọi `GET /api/v1/ai-credits/balance` của chính mình, *Then* chỉ trả dữ liệu user trong JWT; gửi `?userId=` khác bị bỏ qua.

### US-06 — Ước tính & giữ chỗ (reserve) (P0)

**Vai trò:** Người dùng cuối · **Mục tiêu:** biết trước có đủ credit không, tránh gọi AI rồi mới phát hiện thiếu · **Giá trị:** không tốn chi phí AI khi thiếu credit.

**AC-RESERVE-01** — *Given* công thức ước tính (chốt ở mục 4): `est_input_tokens = ceil(bytes(prompt)/4)`; `est_in_buffered = ceil(est_input_tokens × (1 + safety))`; `reserve_micro = est_in_buffered × rate_in + max_output_tokens × rate_out` (biên an toàn áp **lên token đầu vào**, không nhân lên phần đầu ra vì `max_output_tokens` đã là trần cứng); *When* feature `SCAN_CV_UPLOAD` có `max_output_tokens=2.048`, prompt 12.000 byte, `safety=20%`, *Then* `est_in = 3.000 → buffered 3.600`; `reserve = 3.600×150 + 2.048×600 = 540.000 + 1.228.800 = 1.768.800 µc`, `status=RESERVED`, `expires_at = now + 120s`.

**AC-RESERVE-02** — *Given* `balance < reserve`, *When* user gọi endpoint AI, *Then* trả **402** `detail.code=AI_CREDIT_INSUFFICIENT`, `detail={requiredMicro, availableMicro, featureCode}`; **không** gọi provider (call count = 0), **không** có bút toán âm, **không** tạo reservation.

**AC-RESERVE-03** — *Given* reservation `RESERVED`, *When* quá `expires_at` mà chưa settle, *Then* job (chu kỳ ≤ **60 giây**) chuyển `EXPIRED`, hoàn **toàn bộ** số đã giữ, ghi log `WARN ai.reservation.expired` kèm `requestId`.

**AC-RESERVE-04** — *Given* request dùng lại **cùng** `idempotency_key`, *When* reservation đã tồn tại, *Then* không tạo reservation mới, không giữ thêm credit; nếu đang `RESERVED` → **409** `detail.code=AI_REQUEST_IN_PROGRESS`; nếu đã `SETTLED` → trả lại kết quả cũ (AC-IDEMP-04).

**AC-RESERVE-05** — *Given* provider phản hồi chậm 5 giây và có 5 request đồng thời, *When* đo pool connection, *Then* số connection đang mở bởi luồng này **≤ 1** (không có transaction bao quanh lời gọi provider); cụ thể: reserve ở tx ngắn #1 → gọi AI ngoài tx → settle ở tx ngắn #2; và **không** service AI nào còn `@Transactional` bao trùm lời gọi provider (`CvServiceImpl.uploadCv`, `parseCvText`, `StudyProgramServiceImpl.generateProgram`, `AdminPositionServiceImpl.create/updatePosition` phải được tách).

**AC-RESERVE-06** — *Given* validation đầu vào sai (file rỗng, sai định dạng, quá 10 MB, CV text trống, JD trống), *When* request tới, *Then* trả **400** (`BadRequestException` hiện có), **không** reserve, **không** gọi AI; log `INFO` có `requestId`, `featureCode`, `reason`.

### US-07 — Idempotency & requestId (P0)

**Vai trò:** Người dùng cuối (retry do mạng) · **Mục tiêu:** 1 request chỉ bị trừ 1 lần · **Giá trị:** không mất tiền oan khi client retry.

**AC-IDEMP-01** — *Given* mọi request, *When* vào hệ thống, *Then* server sinh `request_id` (UUID, duy nhất) ở filter, đặt vào MDC + response header `X-Request-Id`; client **không** ghi đè được giá trị này.

**AC-IDEMP-02** — *Given* client gửi header `Idempotency-Key` (8..64 ký tự `[A-Za-z0-9_-]`), *When* request xử lý, *Then* giá trị đó được lưu làm `idempotency_key` (unique); *Given* header sai định dạng, *Then* **400** `detail.code=IDEMPOTENCY_KEY_INVALID`, không gọi AI.

**AC-IDEMP-03** — *Given* 2 request **đồng thời** cùng `idempotency_key`, *When* cả hai xử lý, *Then* đúng **1** lần gọi provider, **1** bút toán; request còn lại nhận **409** `AI_REQUEST_IN_PROGRESS` (nếu đang chạy) hoặc replay kết quả (nếu đã xong) — không có trường hợp trừ 2 lần.

**AC-IDEMP-04** — *Given* request đã `SETTLED`, *When* client gửi lại y hệt (cùng `Idempotency-Key`), *Then* trả **200** với kết quả cũ, header `X-Idempotent-Replay: true`, **không** gọi provider (call count vẫn = số lần của lần đầu), **không** có bút toán mới.

**AC-IDEMP-05** — *Given* sổ cái, *Then* có ràng buộc **unique** trên `(request_id, entry_type)` cho loại `USAGE`/`SETTLE`; nỗ lực settle lần 2 ném lỗi bị bắt và biến thành no-op + `WARN ai.settle.duplicate_suppressed`.

**AC-IDEMP-06** — *Given* một request bất kỳ, *When* grep log theo `request_id`, *Then* có ≥ 4 dòng log: bắt đầu, reserve, gọi provider (mỗi attempt 1 dòng), settle/refund; mỗi dòng có `userId`, `featureCode`.

### US-08 — Đo usage thật từ provider, không retry ẩn (P0)

**Vai trò:** Kỹ sư nền tảng · **Mục tiêu:** lấy được `prompt_tokens`/`completion_tokens` thật · **Giá trị:** tính tiền chính xác là điều kiện tiên quyết của mọi thứ.

**AC-METERING-01** — *Given* provider OpenAI-compatible, *When* gateway gọi, *Then* kết quả trả về gồm `content`, `usage{promptTokens, completionTokens, totalTokens}`, `model`, `provider`, `finishReason`; parse đúng `usage.prompt_tokens`/`usage.completion_tokens`.

**AC-METERING-02** — *Given* provider Gemini, *When* gateway gọi, *Then* parse `usageMetadata.promptTokenCount`, `usageMetadata.candidatesTokenCount` và map sang cùng cấu trúc `usage`.

**AC-METERING-03** — *Given* response provider **không** có khối `usage` (hoặc null), *When* gateway xử lý, *Then* kết quả bị coi là **thất bại** (`AI_USAGE_MISSING`), **không** settle theo token, hoàn toàn bộ reservation, ghi log `ERROR` + tăng metric `ai_usage_missing_total` (không dùng ước tính để trừ tiền — xem Q-f).

**AC-METERING-04** — *Given* 1 lần gọi gateway, *When* provider trả 503 một lần rồi thành công, *Then* số HTTP call tới provider = **1** ở tầng `OpenAiClient` (bỏ `MAX_ATTEMPTS=2` và vòng retry 503 trong `callGemini`); mọi retry do khung chung điều khiển theo `max_attempts`.

**AC-METERING-05** — *Given* prompt gồm `system` + `user`, *When* gửi provider, *Then* request body có **2 message** với `role=system` và `role=user`; *Given* system prompt 500 token, *Then* `prompt_tokens` phản ánh phần đó và `cost_micro` tăng tương ứng (test: bật/tắt system prompt → chênh lệch cost > 0).

**AC-METERING-06** — *Given* lần thử thứ `n ≥ 2`, *When* khung gọi lại AI, *Then* prompt gửi provider chứa **thông báo lỗi cụ thể của lần trước** (ví dụ "field `questions` thiếu 2 phần tử", "JSON không hợp lệ", "`score` ngoài 0..100") — test so sánh 2 payload: lần 1 ≠ lần 2, và lần 2 chứa chuỗi lỗi.

**AC-METERING-07** — *Given* `finish_reason='length'` (bị cắt do `max_tokens`), *When* đánh giá kết quả, *Then* hành vi theo Q-f (khuyến nghị: **thất bại**, hoàn 100%, không trả kết quả rỗng/cụt); test có case này ở unit test của bộ đánh giá schema.

**AC-METERING-08** — *Given* `response_format` và `max_tokens`/`temperature` hiện đang **global** trong `AIConfig`, *When* khung dựng request, *Then* các tham số này lấy từ `ai_feature_config` của feature (không đọc `AIConfig.maxTokens` nữa), không còn giá trị mặc định 4.096 áp cho mọi feature.

**AC-METERING-09** — *Given* instruction hiện bị trộn với dữ liệu trong 1 chuỗi `user` (xem mục 11), *When* khung dựng request, *Then* body có `role=system` = `ai_feature_config.system_prompt` (**chỉ luật/schema, không có dữ liệu người dùng**) và `role=user` = **chỉ dữ liệu thô** (CV text / JD text); ở attempt ≥ 2, `role=user` được nối thêm khối `Lỗi lần trước: <chi tiết>`; test khẳng định `system` message **giống hệt** giữa các attempt và **không** chứa nội dung CV/JD.

### US-09 — Settle khi thành công & hoàn 100% khi thất bại (P0)

**Vai trò:** Người dùng cuối · **Mục tiêu:** chỉ trả cho **một** kết quả thành công · **Giá trị:** công bằng, đối soát được.

**AC-SETTLE-01** — *Given* request thành công, *When* settle, *Then* `billed_micro = ceil(promptTokens_win × rate_in + completionTokens_win × rate_out)` **chỉ tính cho lần thử tạo ra kết quả user nhận được**, làm tròn **lên** tại mốc µc, và chỉ **1** bút toán điều chỉnh khi settle (`entryType=USAGE`, `charge_count=1`) với `amount_micro = reserve_micro − billed_micro` (**dương** = hoàn phần dư, **âm** = thu thêm khi vượt giữ chỗ) — nhờ vậy `RESERVE + SETTLE` cộng lại đúng `−billed_micro`; `provider_cost_micro` của **mọi** attempt được ghi log nhưng **không** cộng vào `billed_micro`.

**AC-SETTLE-02** — *Given* `reserved=1.768.800`, `cost thật=1.050.000`, *When* settle, *Then* hoàn `718.800 µc`, số dư giảm đúng `1.050.000 µc`; ledger có 2 dòng: `RESERVE -1.768.800` và `SETTLE +718.800` (net −1.050.000), cả hai cùng `request_id`.

**AC-SETTLE-03** — *Given* settle thành công, *When* trả response, *Then* HTTP **200**, body **giữ nguyên** cấu trúc `ApiResponse`/data như hiện tại (không phá FE), thêm header `X-AI-Credits-Charged`, `X-AI-Credits-Reserved`, `X-AI-Credits-Balance`, `X-AI-Price-Version`.

**AC-SETTLE-04** — *Given* cost thật **lớn hơn** reservation (dù đã có biên an toàn), *When* settle, *Then* trừ thêm phần chênh nếu số dư đủ; nếu không đủ: trừ đến khi `balance=0`, ghi dòng `status=SHORTFALL` với `amount_micro = 0` và lưu `shortfall_micro` ở cột riêng của `ai_credit_tx` (không ghi vào `amount_micro`, để giữ INV-2: `SUM(amount_micro) = balance`), log `ERROR ai.settle.shortfall`, tăng metric — **số dư không bao giờ âm**.

**AC-SETTLE-05** — *Given* quá trình settle ném exception (DB lỗi) **sau khi** đã trả kết quả cho client, *When* xử lý, *Then* reservation **không** bị mất: ghi `SETTLE_PENDING` + đăng ký retry (job/outbox), tối đa 3 lần; nếu vẫn thất bại → `RECONCILE_REQUIRED` + alert (Q-i).

**AC-SETTLE-06** — *Given* 1 request có 3 attempt (attempt 1 sai schema, attempt 2 timeout, attempt 3 thành công) với token lần lượt (3.000/900), (0/0), (3.100/950), *When* settle, *Then* `billed_micro` **chỉ** tính từ attempt 3, `provider_cost_micro` = tổng của cả 3, và `ai_usage_log` có 3 dòng: attempt 1 `billed_micro=0`, attempt 2 `billed_micro=0`, attempt 3 `billed_micro>0`.

**AC-REFUND-01** — *Given* provider lỗi (5xx/timeout/content-filter) hoặc kết quả sai schema sau **tất cả** `max_attempts`, *When* kết thúc request, *Then* hoàn **100%** reservation, `status=REFUNDED`, **không** có bút toán `USAGE`, HTTP **502** `detail.code=AI_UPSTREAM_FAILED`, log `ERROR` kèm `requestId`, `attempts`, `lastError`.

**AC-REFUND-02** — *Given* bất kỳ exception nào xảy ra sau khi đã reserve (kể cả lỗi mapping/parse/DB), *When* request kết thúc, *Then* số dư **trở lại đúng** giá trị trước request (test: đo balance trước/sau khi mock ném exception ở 3 vị trí khác nhau trong khung).

**AC-REFUND-03** — *Given* request thành công ở **lần thử thứ 3** (2 lần trước sai schema), *When* settle, *Then* user **chỉ trả token của lần 3**; 2 lần trước ghi `provider_cost_micro > 0` với `billed_micro = 0`; `ai_usage_log` có `attempt_count=3` + breakdown từng lần để báo cáo AC-OPS-03 thấy phần nền tảng gánh.

**AC-REFUND-04** — *Given* ngân sách thời gian request `budgetMs=90000`, *When* tổng thời gian (gồm retry + backoff) vượt ngân sách, *Then* dừng, hoàn 100%, HTTP **502** `detail.code=AI_TIMEOUT_BUDGET_EXCEEDED`.

**AC-REFUND-05** — *Given* validation đầu vào thất bại **trước** khi reserve, *Then* **không** có bút toán nào (không dòng ledger nào được tạo cho request đó).

### US-10 — Shadow mode & công tắc bật trừ thật theo feature (P1)

**Vai trò:** DevOps/Admin · **Mục tiêu:** thử nghiệm an toàn trước khi trừ tiền thật · **Giá trị:** triển khai không rủi ro doanh thu/uy tín.

**AC-SHADOW-01** — *Given* `ai.credit.mode=SHADOW` (hoặc `ai_feature_config.billing_mode=SHADOW`), *When* user dùng chức năng AI, *Then* request chạy **200**, AI được gọi thật, `ai_usage_log` ghi `cost_micro`, `would_charge_micro`, `charged_micro=0`; **không** có dòng nào trong sổ credit; header `X-AI-Credits-Shadow: <would_charge>`.

**AC-SHADOW-02** — *Given* user có `balance=0` và mode `SHADOW`, *When* gọi 5 feature khác nhau, *Then* tất cả trả **200** (không bị 402), và 5 dòng `would_charge_micro` > 0 được ghi.

**AC-SHADOW-03** — *Given* `SCAN_CV_UPLOAD` ở `ENFORCE` và `AI_INTERVIEW_QUESTION` ở `SHADOW`, *When* user hết credit dùng lần lượt 2 chức năng, *Then* lần 1 trả **402** (không gọi AI), lần 2 trả **200** (gọi AI, không trừ) — độc lập hoàn toàn theo feature.

**AC-SHADOW-04** — *Given* sự cố, *When* đổi `billing_mode` của **tất cả** feature về `SHADOW` (hoặc `enabled=false` để tắt hẳn) trong DB, *Then* hiệu lực ≤ **60 giây**, không cần restart, không cần deploy.

**AC-SHADOW-05** — *Given* chuyển 1 feature từ `SHADOW` → `ENFORCE`, *When* so sánh 24h trước/sau, *Then* báo cáo có `would_charge` (shadow) vs `charged` (enforce), chênh lệch ≤ 5% trên cùng lưu lượng mẫu; đây là điều kiện go/no-go để bật ENFORCE.

**AC-SHADOW-06** — *Given* mode `OFF`, *When* feature bị tắt, *Then* endpoint trả **503** `FEATURE_DISABLED` (không gọi AI, không ghi log usage), không ảnh hưởng feature khác.

### US-11 — Rate limit, log vận hành, đối soát & admin read-only (P1)

**Vai trò:** Người dùng cuối + Admin + Ops · **Mục tiêu:** chống lạm dụng, có số liệu để đối soát và xử lý khiếu nại · **Giá trị:** vận hành được, không "mất tiền âm thầm".

**AC-RATE-01** — *Given* hạn mức `20 request/phút/user/feature` (cấu hình), *When* request thứ 21 trong cùng phút, *Then* trả **429** `detail.code=AI_RATE_LIMITED`, header `Retry-After`, **không** gọi AI, **không** trừ credit.

**AC-RATE-02** — *Given* quota ngày hiện có (`ai_credit_usage.daily_limit=20`), *When* user vượt quota, *Then* trả **429** `detail.code=AI_DAILY_LIMIT_REACHED` (không phải **400** như hành vi `BadRequestException` hiện tại); bộ đếm phải **nguyên tử** (unique `(user_id, usage_date)` + increment có khoá/`UPDATE ... SET count=count+1`).

**AC-RATE-03** — *Given* 50 request đồng thời của 1 user khi còn đúng 10 lượt quota, *When* chạy, *Then* đúng **10** request được xử lý, 40 request **429** (không có trường hợp 11+ lọt).

**AC-RATE-04** — *Given* bất kỳ request AI nào, *When* ghi log, *Then* mỗi dòng log là JSON có: `request_id`, `user_id`, `feature_code`, `provider`, `model`, `attempt`, `input_tokens`, `output_tokens`, `cost_micro`, `charged_micro`, `reservation_id`, `mode`, `duration_ms`, `outcome`; **không** chứa nội dung prompt/response/CV/audio ở level INFO.

**AC-OPS-01** — *Given* job đối soát `@Scheduled` (mỗi **10 phút**, tái dùng pattern `PayosServiceImpl.reconcilePendingPayments`), *Then* xử lý 3 việc: (a) reservation `RESERVED` quá `expires_at` → `EXPIRED` + hoàn; (b) `SETTLE_PENDING` quá 60 giây → retry settle (max 3); (c) đối chiếu `SUM(ledger.amount_micro)` vs `balance` cho user phát sinh trong 24h → lệch thì `ERROR` + alert, **không** tự sửa số dư.

**AC-OPS-02** — *Given* endpoint admin `GET /api/v1/admin/ai-credits/transactions?userId&from&to&type&page&size`, *When* gọi với `size=200`, *Then* **400** (giới hạn `size ≤ 100`); trả `Page` gồm `requestId`, `type`, `amountMicro`, `balanceAfterMicro`, `featureCode`, `provider`, `model`, `inputTokens`, `outputTokens`, `costMicro`, `createdAt`.

**AC-OPS-03** — *Given* endpoint admin `GET /api/v1/admin/ai-credits/usage-summary?from&to`, *Then* trả theo `feature_code`: `requestCount`, `successCount`, `failCount`, `inputTokens`, `outputTokens`, `costMicro` (chi phí thật), `chargedMicro` (credit thu), `marginPercent`.

**AC-OPS-04** — *Given* role `USER` gọi bất kỳ endpoint `/api/v1/admin/ai-credits/**`, *Then* **403**; `STAFF` → **403**; chưa đăng nhập → **401**.

**AC-OPS-05** — *Given* user khiếu nại "bị trừ oan", *When* admin tra theo `requestId`, *Then* xem được đầy đủ: reservation, các attempt (token từng lần), đơn giá snapshot, kết quả settle — đủ kết luận mà không cần đọc log server (đợt này **chỉ đọc**).

**AC-OPS-06** — *Given* endpoint admin `GET /api/v1/admin/ai-credits/usage-summary?from&to`, *Then* mỗi dòng theo `feature_code` có thêm `providerCostMicro` (tổng mọi attempt), `billedMicro` (chỉ lần thắng), `wastedCostMicro = providerCostMicro − billedMicro` và `retryCostRatio`; *Given* `retryCostRatio > 0.15` trong 24h, *Then* hệ thống ghi `WARN ai.retry_cost_high` kèm `feature_code`.

### US-12 — Hạn mức tháng: grant miễn phí + trần chi tiêu (P1)

**Vai trò:** Chủ nền tảng · **Mục tiêu:** giới hạn thiệt hại khi lộ tài khoản · **Giá trị:** kẻ tấn công không đốt được toàn bộ số dư đã mua.

**AC-QUOTA-01** — *Given* user mở kỳ đầu tiên, *When* kỳ bắt đầu, *Then* hệ thống cấp `monthly_grant_credits = 20` (cấu hình `ai.credit.monthly-grant-credits`), tạo dòng `ai_credit_period(user_id, period=YYYY-MM, granted_micro=20_000_000, used_micro=0)` và 1 bút toán `GRANT +20_000_000`; cấp **idempotent** (khởi động lại/chạy job nhiều lần không nhân đôi).

**AC-QUOTA-02** — *Given* grant còn dư 5 credit, *When* sang kỳ mới, *Then* grant mới = 20 credit và 5 credit cũ **không** cộng dồn, không chuyển thành số dư mua.

**AC-QUOTA-03** — *Given* thứ tự trừ, *When* settle, *Then* trừ **grant trước**, sau đó mới trừ số dư mua; tổng đã trừ từ **số dư mua** trong kỳ ≤ `monthly_cap_credits = 200` (cấu hình `ai.credit.monthly-cap-credits`).

**AC-QUOTA-04** — *Given* số dư mua đã chạm trần kỳ, *When* user gọi chức năng AI, *Then* **429** `detail.code=AI_MONTHLY_CAP_REACHED`, `detail={capMicro, usedPaidMicro, resetAt, featureCode}` + header `Retry-After`, **không** gọi AI, **không** reserve.

**AC-QUOTA-05** — *Given* grant đã hết nhưng số dư mua còn và chưa chạm trần, *When* user gọi, *Then* **200**, trừ từ số dư mua, KHÔNG trả 429.

**AC-QUOTA-06** — *Given* grant và cap trong cấu hình, *When* đổi giá trị, *Then* hiệu lực ≤ 60s, không cần restart; kỳ hiện tại giữ giá trị đã cấp (không hồi tố).

**AC-QUOTA-07** — *Given* kịch bản lộ tài khoản, *When* kẻ tấn công gọi liên tục, *Then* thiệt hại tối đa trong kỳ = `grant + cap` (mặc định 220 credit), giới hạn thêm bởi rate limit 20 req/phút/feature ⇒ **429** thay vì đốt hết số dư.

### US-13 — Admin quản lý giá & cấu hình chức năng (P0, bổ sung theo yêu cầu)

**Vai trò:** Admin · **Mục tiêu:** tự chỉnh giá cơ bản từng chức năng khi giá provider/gói dịch vụ thay đổi · **Giá trị:** không cần release code để đổi giá.

**AC-ADMIN-PRICE-01** — *Given* admin đã đăng nhập, *When* gọi `GET /api/v1/admin/ai-pricing?featureCode&page&size`, *Then* **200** trả danh sách giá **hiện hành + lịch sử** theo `featureCode`, mỗi dòng: `featureCode`, `billingMode (FIXED|METERED)`, `unit`, `priceMicroPerUnit`, `effectiveFrom`, `active`.

**AC-ADMIN-PRICE-02** — *Given* admin gửi `POST /api/v1/admin/ai-pricing` với `{featureCode, billingMode, unit, priceMicroPerUnit, effectiveFrom}`, *Then* **201** và giá mới có hiệu lực từ `effectiveFrom`; *Given* `priceMicroPerUnit < 0` hoặc `> 100_000_000` ⇒ **400**; *Given* trùng `(featureCode, effectiveFrom)` ⇒ **409**.

**AC-ADMIN-PRICE-03** — *Given* admin gửi `PUT /api/v1/admin/ai-features/{code}` với `{enabled, billingMode, chargeable, baseCostMicro, maxAttempts, maxOutputTokens, maxInputTokens, model}`, *Then* **200**, cấu hình có hiệu lực ≤ 60s, và ghi **1 dòng `admin_audit_log`** chứa `actorId`, `action=AI_FEATURE_UPDATE`, `before`, `after`.

**AC-ADMIN-PRICE-04** — *Given* admin đổi giá, *When* giao dịch cũ được đọc lại, *Then* vẫn hiển thị `price_snapshot` cũ; **không hồi tố**; số liệu `provider_cost_micro` vs `billed_micro` theo feature vẫn tính đúng.

**AC-ADMIN-PRICE-05** — *Given* role `STAFF` hoặc `USER` gọi `/api/v1/admin/ai-pricing` hoặc `PUT /admin/ai-features/{code}`, *Then* **403**; chưa đăng nhập → **401**.

**AC-ADMIN-PRICE-06** — *Given* feature đang `billing_mode=METERED`, *When* admin cố đổi sang `METERED` mà thiếu dòng giá `TEXT_INPUT`/`TEXT_OUTPUT` hiệu lực, *Then* **409** `detail.code=PRICE_INCOMPLETE` — fail closed, không để chức năng chạy khi chưa có giá.

**AC-ADMIN-PRICE-07** — *Given* admin đổi `billing_mode` từ `FIXED` sang `METERED` (hoặc ngược lại) trên chức năng đang `ENFORCE`, *Then* request kế tiếp dùng kiểu mới; giao dịch đang chạy giữ `price_snapshot` cũ.

---

## 4. Khái niệm & công thức nghiệp vụ cần chốt

| Khái niệm | Định nghĩa / công thức | Ghi chú kiểm chứng |
|---|---|---|
| **Đơn vị credit** | Sổ cái lưu **`micro-credit` (µc), BIGINT, số nguyên**. `1 credit = 1.000.000 µc`. Neo giá nội bộ đề xuất: `1 credit = 0,001 USD` (≈ 25 VND) — minh hoạ, chờ chốt Q-c | `AiCreditLedger.amount` hiện là `Integer` credit nguyên ⇒ không đủ độ phân giải (1 lần scan CV ≈ 1,05 credit); cần BIGINT |
| **Quy tắc làm tròn** | Mọi phép tính tiền dùng `ceil` tới **1 µc**; **không** làm tròn từng phần rồi cộng (tính tổng rồi ceil) | Tránh "trừ lên" nhiều lần gây thiệt user |
| **Đơn giá** | `price_micro_per_unit` theo `unit ∈ {TEXT_INPUT, TEXT_OUTPUT, AUDIO_SECOND, FIXED_REQUEST}`, khoá `(provider, model, unit, effective_from)`; ví dụ test: input 150 µc/token, output 600 µc/token, audio 100.000 µc/giây, fixed 1.500.000 µc | Chưa tồn tại bảng giá trong code |
| **Ước tính input token** | `est_input_tokens = ceil(utf8Bytes(system+user prompt)/4)` (heuristic 4 byte/token) | Là **giả định**; có thể thay bằng tokenizer chính xác nếu cần |
| **Giữ chỗ tối đa** | `est_in_buffered = ceil(est_input_tokens × (1 + safety_pct))`; `reserve_micro = est_in_buffered × rate_in + max_output_tokens × rate_out`; `safety_pct` mặc định **20%**; FIXED_REQUEST: `reserve = fixed_price`; AUDIO: `reserve = ceil(est_duration_s × (1 + safety_pct) × rate_audio)`. Biên an toàn **chỉ áp lên phần ước tính**, không nhân lên `max_output_tokens` (đó là trần cứng) | `max_output_tokens` là trần cứng ⇒ reserve thực chất là upper bound |
| **Chi phí provider (thật)** | `provider_cost_micro = ceil(Σ_attempts (promptTokens_i × rate_in_snapshot + completionTokens_i × rate_out_snapshot))`; audio: `ceil(Σ duration_s × rate_audio_snapshot)`. Đây là tiền nền tảng trả provider, **không phải** tiền thu user | Ghi cho **mọi** attempt, kể cả attempt lỗi |
| **Chi phí thu user (billed)** | `billed_micro = ceil(promptTokens_win × rate_in_snapshot + completionTokens_win × rate_out_snapshot)` — **chỉ lần thử tạo ra kết quả user nhận được**; mọi attempt khác `billed_micro = 0` | Chốt ở Q-g: lỗi schema/truncate/upstream/content-filter là chi phí nền tảng |
| **Nguồn giá theo `billing_mode`** | `FIXED` ⇒ chỉ dùng dòng `FIXED_REQUEST` (`provider='internal'`, `model=<featureCode>`); `METERED` ⇒ chỉ dùng `TEXT_INPUT` + `TEXT_OUTPUT` (audio: `AUDIO_SECOND`). Thiếu dòng giá tương ứng ⇒ **503** `PRICE_NOT_CONFIGURED` (fail-closed). **Không** trộn 2 loại cho 1 feature | Chốt ở mốc 1 |
| **Miễn phí** | `chargeable=false` ⇒ `reserve_micro=0`, không ghi sổ credit, nhưng **vẫn** ghi `ai_usage_log` với `provider_cost_micro` thật | Q-e (admin/batch) |
| **Snapshot đơn giá** | Giao dịch lưu `price_snapshot` (JSON: `price_id`, `effective_from`, các rate) + `provider` + `model`; **không** join bảng giá khi đọc lại | Yêu cầu "đổi bảng giá không làm lệch dữ liệu cũ" |
| **requestId** | Server sinh ở filter (UUID), vào MDC + header `X-Request-Id`; **không** lấy từ client | Q-k |
| **idempotencyKey** | Tuỳ chọn từ client qua header `Idempotency-Key` (8..64 ký tự), unique trong sổ; không có thì NULL | Pattern giống `wallet_transactions.idempotency_key` unique |
| **Trạng thái giao dịch** | `RESERVED` → `SETTLED` \| `REFUNDED` \| `EXPIRED`; thêm `SETTLE_PENDING`, `RECONCILE_REQUIRED`, `SHORTFALL`; `SHADOW` chỉ ở `ai_usage_log` (không vào sổ) | Cột `status` dạng VARCHAR (không dùng ENUM — bài học `wallet_transactions.type` ở V11) |
| **Loại bút toán** | `PURCHASE`(+), `BONUS`(+), `RESERVE`(−), `SETTLE_ADJUST`(+hoàn dư/−thu thêm), `REFUND`(+), `ADJUST`(±) | Giữ tương thích `AiCreditTxType` cũ (PURCHASE/USAGE/REFUND/BONUS) bằng mapping |
| **Bảng đề xuất** | `ai_feature_config`, `ai_price`, `ai_credit_balance(user_id PK, balance_micro BIGINT, version, updated_at)`, `ai_credit_period(user_id, period YYYY-MM, granted_micro, grant_used_micro, paid_used_micro)`, `ai_credit_tx` (sổ cái, ≥ `request_id`, `idempotency_key`, `status`, `amount_micro`, `balance_after_micro`, `price_snapshot`, `expires_at`), `ai_usage_log` (mọi lần gọi/mọi attempt, kể cả shadow & admin free) | `ai_credit_ledger` cũ: tái dùng hay tạo bảng mới → Q-n |
| **Migration** | File `V12__ai_credit_metering.sql` (chạy tay; Flyway đang `enabled=false`, schema do `ddl-auto=update`) — **không** phải V17 | Đã đọc `application.yml` |
| **Chu kỳ/TTL** | `reservation_ttl = 120s` (`ai.credit.reservation-ttl-seconds`), job 60s; `settle_retry` 3 lần/60s; đối soát 10 phút | Lấy cảm hứng từ `payOS.reconcile-*` |

### Fixture test số học

| Feature | Prompt | max_output | reserve | usage thật | cost | hoàn lại |
|---|---|---|---|---|---|---|
| `SCAN_CV_UPLOAD` | 12.000 ký tự → 3.000 token, +20% safety = 3.600 | 2.048 | **1.768.800 µc** | 3.000 in / 1.000 out | **1.050.000 µc** | 718.800 µc |
| `AI_INTERVIEW_TRANSCRIBE` | 30 giây audio | – | **3.000.000 µc** | 30 s | **3.000.000 µc** | 0 |
| `EXPORT_REPORT` (non-AI) | – | – | **1.500.000 µc** | – | **1.500.000 µc** | 0 |

---

## 5. Invariant / quy tắc bất biến

| # | Invariant | Cách kiểm |
|---|---|---|
| INV-1 | `balance_micro ≥ 0` tại mọi thời điểm, mọi user | CHECK constraint + test đồng thời (AC-BALANCE-02) |
| INV-2 | `balance_micro = SUM(ai_credit_tx.amount_micro)` của user | Test sau mỗi 100 giao dịch + job AC-OPS-01(c) |
| INV-3 | Mỗi `request_id` sinh **tối đa 1** `RESERVE`, **tối đa 1** `SETTLE`/`REFUND`; tổng âm ròng ≤ `reserve` | Unique index + AC-IDEMP-03/05 |
| INV-4 | `SUM(amount_micro cùng request_id) = -cost_micro` khi `SETTLED`; `= 0` khi `REFUNDED`/`EXPIRED` | Query đối soát theo request |
| INV-5 | Reservation `RESERVED` không tồn tại quá `ttl + 2×jobInterval` (mặc định ≤ 6 phút) | Job + alert |
| INV-6 | Chỉ bút toán của đúng `request_id` được settle | Code review + unique |
| INV-7 | Lời gọi provider **không** chạy trong transaction DB | AC-RESERVE-05 + test pool |
| INV-8 | Feature/model/system prompt/giới hạn token **chỉ** đọc từ cấu hình server; client gửi bị bỏ qua | AC-FEATURE-CFG-01 |
| INV-9 | Mỗi giao dịch lưu **đơn giá snapshot**; đọc lại không phụ thuộc bảng giá hiện tại | AC-PRICING-03 |
| INV-10 | Request `chargeable=false` **không** tạo bút toán nhưng **luôn** có `ai_usage_log` với `cost_micro` > 0 | AC-FEATURE-CFG-06 |
| INV-11 | Không lời gọi AI nào phát sinh **ngoài** gateway (kể cả job/batch/nền) trừ allowlist | AC-MIG-01 / AC-BYPASS-02 |
| INV-12 | Trạng thái chỉ đi theo: `RESERVED→SETTLED/REFUNDED/EXPIRED`, `SETTLE_PENDING→SETTLED/RECONCILE_REQUIRED`; không quay lại `RESERVED` | Test state machine + CHECK |

---

## 6. Ma trận kết quả

| Kết quả | Gọi AI? | Trừ credit? | Trạng thái giao dịch | HTTP + mã lỗi | Log |
|---|---|---|---|---|---|
| **1. Không đủ credit** | **Không** (call count = 0) | **Không** | Không tạo reservation | **402** `detail.code=AI_CREDIT_INSUFFICIENT`, `detail={requiredMicro, availableMicro, featureCode}` | `WARN` + metric `ai_credit_insufficient_total{feature}`, có `requestId`, `userId` |
| **2. Thành công + kết quả hợp lệ** | **Có** (1..`max_attempts`) | **Có**, đúng 1 lần, **chỉ theo token của lần thử tạo ra kết quả user nhận**; các lần thử hỏng nền tảng chịu; hoàn phần giữ chỗ dư | `RESERVED` → `SETTLED` | **200** + header `X-AI-Credits-Charged` | `INFO` đầy đủ trường (AC-RATE-04); `attempt_count`; mỗi attempt 1 dòng có `provider_cost_micro`, chỉ lần thắng có `billed_micro` > 0 |
| **3a. Thất bại do provider** (5xx/timeout/content filter) | **Có** | **Không** — hoàn 100% | `RESERVED` → `REFUNDED` | **502** `AI_UPSTREAM_FAILED` | `ERROR` + `lastError`, `attempts` |
| **3b. Thất bại do kết quả sai** sau `max_attempts` | **Có** | **Không** — hoàn 100% | `RESERVED` → `REFUNDED` | **502** `AI_INVALID_OUTPUT` | `ERROR` + `validationErrors[]` |
| **3c. Thiếu `usage` từ provider** | **Có** | **Không** — hoàn 100% | `RESERVED` → `REFUNDED` | **502** `AI_USAGE_MISSING` | `ERROR` + alert |
| **Tiền đề: sai đầu vào** | **Không** | **Không** | Không có bản ghi | **400** | `INFO`, `reason` |
| **Tiền đề: thiếu cấu hình** (feature tắt / không có giá) | **Không** | **Không** | Không có bản ghi | **503** `FEATURE_DISABLED` / `PRICE_NOT_CONFIGURED` | `ERROR` |
| **Tiền đề: vượt hạn mức** | **Không** | **Không** | Không có bản ghi | **429** `AI_RATE_LIMITED` / `AI_DAILY_LIMIT_REACHED` | `WARN` |
| **Ngoại lệ: trả kết quả xong mới lỗi trừ tiền** | Đã gọi | Chưa trừ được → retry | `SETTLE_PENDING` → `SETTLED`/`RECONCILE_REQUIRED` | **200** | `ERROR` + alert + báo cáo đối soát |

---

## 7. Câu hỏi mở & khuyến nghị

### Q-a. Ai sở hữu vòng retry? — **ĐÃ CHỐT: framework**
**Vấn đề:** `OpenAiClient` tự retry (`MAX_ATTEMPTS=2`, `callGemini` 3 lần/503) trong khi yêu cầu là "retry kèm phản hồi lỗi, tối đa theo cấu hình từng feature". Hai nơi retry ⇒ số lần thử thực tế = `framework × client`, không kiểm soát được chi phí.
**Phương án:** (1) Giữ retry ở client, framework không retry — sai yêu cầu; (2) **Chuyển retry lên framework**, client gọi đúng 1 lần và trả `usage`; (3) Cả hai (framework retry, client chỉ retry lỗi mạng idempotent).
**Khuyến nghị: (2)**, thêm ngoại lệ nhỏ: chỉ retry 503 **trước khi** có nội dung trả về, và tính nó vào `max_attempts` của feature. Lý do: chỉ framework mới biết ngân sách thời gian, `max_attempts`, prompt feedback, tổng token, và mới ghi được log per-attempt.
**Đã chốt:** chuyển toàn bộ retry lên framework; `OpenAiClient` gọi đúng **1 lần** và trả `content + usage + finishReason`; bỏ `MAX_ATTEMPTS` và vòng retry 503 trong `callGemini`.

### Q-b. `OpenAiClient` đổi chữ ký trả `content + usage` — ảnh hưởng 8 call site thế nào?
**Vấn đề:** `chat()`, `chatJson()`, `chatJsonEval()`, `parseCv()`, `extractRequiredSkills()` đều trả `String`/`JsonNode`; đổi sang `AiResponse{content, usage}` phá tất cả caller.
**Phương án:** (1) Đổi hết chữ ký + sửa caller trong 1 PR; (2) Thêm method mới (`chatWithUsage`, `chatJsonWithUsage`), giữ method cũ làm wrapper `deprecated`; (3) Adapter `AiProviderGateway` bọc `OpenAiClient`, call site cũ giữ nguyên (vi phạm mục tiêu).
**Khuyến nghị: (2) rồi (1)** — giai đoạn shadow dùng wrapper `deprecated`, sau khi 8/8 call site đã chuyển thì **xoá** method cũ để compiler chặn hồi quy.

### Q-c. Đơn vị credit và tỷ lệ token→credit?
**Vấn đề:** credit hiện là `Integer` nguyên; 1 lần scan CV ≈ $0,0009. Không phản ánh usage nếu 1 credit = 1 lượt; không hợp lý với VND nếu 1 credit = 1 token. `/balance` hiện trả số nguyên cho FE.
**Phương án:** (1) 1 credit = 1 lượt gọi; (2) lưu nano-USD nguyên; (3) lưu **micro-credit**, `1 credit = 1.000.000 µc`, neo `1 credit ≈ 0,001 USD`.
**Khuyến nghị: (3)**; hiển thị `balance = floor(balance_micro/1e6)` (giữ field cũ) + thêm `balanceMicro`. **Cần bạn chốt** tỷ lệ neo vì ảnh hưởng giá gói `ai_credit_packages`.

### Q-d. Ước tính giữ chỗ & trường hợp ước tính **thấp** hơn thực tế
**Phương án:** (1) Cho phép số dư âm tạm (vi phạm INV-1); (2) Chặn không cho cost > reserve (nền tảng chịu lỗ); (3) Reserve có biên 20%; nếu vẫn vượt: trừ đến `balance=0` + dòng `SHORTFALL` + alert, **không** âm.
**Khuyến nghị: (3)** + luôn `max_output_tokens` ≤ trần cấu hình; `MAX_OUTPUT_TOKENS` > 4.096 cần review.

### Q-e. Chức năng admin-only có tính credit cho admin?
**Vấn đề:** `extractRequiredSkills` do admin gọi và **còn** gọi ngầm khi create/update position; `generateQuestions` sinh **batch 20** câu.
**Phương án:** (1) Tính như user; (2) `chargeable=false` cho admin (chỉ log cost thật); (3) `chargeable=false` cho admin + `chargeable=true` cho user, nhưng batch tính theo số **câu user thực sự nhận**.
**Khuyến nghị: (3)**. Hệ quả đối soát: chi phí batch vượt credit thu ⇒ phải ghi đủ `cost_micro` để báo cáo AC-OPS-03.

### Q-f. "Thành công" được định nghĩa thế nào?
**Phương án:** (1) Bất kỳ phản hồi non-empty; (2) **Chặt**: khác rỗng + `finish_reason=stop` + đúng schema/đủ trường + khớp nội dung gốc (validator riêng theo feature); (3) Như (2) nhưng `finish_reason=length` vẫn tính thành công.
**Khuyến nghị: (2)**. `finish_reason=length` ⇒ thất bại + hoàn tiền. Content filter ⇒ thất bại, không trừ. Thiếu `usage` ⇒ thất bại.

### Q-g. Retry có bị tính tiền không? — **ĐÃ CHỐT: user chỉ trả lần tạo ra kết quả nhận được**
**Phương án:** (1) User trả **tổng token mọi lần thử**; (2) chỉ trả lần tạo ra kết quả user nhận, retry là chi phí nền tảng; (3) trả tổng nhưng có trần `max_attempts`, lỗi hạ tầng thì hoàn toàn bộ.
**Đã chốt: (2)** theo yêu cầu người dùng. Lý do: retry vì AI trả sai schema / bị cắt vì `max_output_tokens` / content-filter đều là **lỗi của hệ thống** (prompt, validator, cấu hình), không phải lỗi người dùng — bắt user trả là sai và không bảo vệ được khi có khiếu nại. Tất cả attempt hỏng ⇒ hoàn 100%, user trả 0.
**Bắt buộc kèm theo:** (a) log tách `provider_cost_micro` (mọi attempt) vs `billed_micro` (chỉ lần thắng); (b) metric `retry_cost_ratio = 1 − Σbilled/Σprovider_cost`, alert khi vượt **15%** ⇒ hành động là **cải thiện prompt/validator**, không phải tăng giá; (c) chặn chi phí bất khả kháng từ input bằng `max_input_tokens` theo feature, vượt ⇒ **400 trước khi reserve** (AC-RESERVE-07).

### Q-h. Reservation TTL & đối soát giao dịch treo?
**Phương án:** (1) Job `@Scheduled` quét `expires_at`; (2) lazy cleanup khi user gọi request mới; (3) cả hai + endpoint admin "chạy đối soát ngay".
**Khuyến nghị: (1) làm nền tảng** (TTL 120s, job 60s), **thêm (2)** như fast-path, **(3) hoãn**.

### Q-i. Nếu trừ credit thất bại SAU khi đã trả kết quả?
**Phương án:** (1) Bỏ qua; (2) Outbox/retry job; (3) Settle **trước** khi trả response (nhưng nếu settle fail thì user không nhận được kết quả dù đã tốn tiền).
**Khuyến nghị: (2)** — `SETTLE_PENDING` + retry 3 lần + `RECONCILE_REQUIRED` + alert, **vẫn trả kết quả** ở request gốc.

### Q-j. Rate limit theo user: theo phút hay theo feature, lưu ở đâu, vượt thì gì?
**Phương án:** (1) In-memory bucket (1 instance); (2) Đếm DB theo `(user, feature, phút)` + quota ngày; (3) Cả hai.
**Khuyến nghị: (3)**; vượt ⇒ **429** + `Retry-After` (không trả 400 như hiện tại).

### Q-k. Client gửi `requestId` hay server sinh?
**Khuyến nghị: (3)** — `requestId` **luôn** do server sinh (log/đối soát), `Idempotency-Key` tuỳ chọn của client chỉ dùng chống trừ trùng (validate + unique + 409).

### Q-l. Transcribe/audio: đơn vị giá và nguồn duration?
**Phương án:** (1) Giá theo giây, lấy duration từ response, không có thì ước tính từ bitrate; (2) giá theo token audio; (3) `chargeable=false` đợt này.
**Khuyến nghị: (1)** với `usage_estimated=true` khi ước tính; nếu provider trả token audio thì dùng token.

### Q-m. Số phận legacy `/api/v1/ai-credits/*` và `useCredit`?
**Vấn đề:** `useCredit()` trừ 1 credit phẳng, không idempotent, mở cho mọi user authenticated; `getBalance()` = `SUM(amount)` (O(n), không khoá).
**Phương án:** (1) Xoá ngay; (2) giữ nhưng map sang sổ mới, `/use` trả lỗi deprecated; (3) giữ nguyên.
**Đã chốt: (2)** — `/balance`, `/packages`, `/purchase` giữ (map sang sổ mới); `/use` trả **400** `USE_CREDIT_DEPRECATED` (không dùng 410, để FE hiện tại hiển thị được thông báo); `getBalance` đọc `ai_credit_balance`.

### Q-n. Tái dùng `ai_credit_ledger` hay tạo bảng mới?
**Vấn đề:** bảng cũ thiếu `request_id`, `idempotency_key`, `status`, `price_snapshot`; `amount` là `Integer`.
**Phương án:** (1) ALTER bảng cũ (rủi ro trên dữ liệu thật, `ddl-auto=update` không ALTER kiểu an toàn); (2) bảng mới `ai_credit_tx` + migrate + bảng cũ read-only; (3) bảng mới, không migrate (mất lịch sử).
**Đã chốt: (2)** — bảng mới `ai_credit_tx` + migrate `amount × 1e6`; script chạy tay (`V12`) + job đối chiếu 1 lần xác nhận "tổng trước = tổng sau".
**Về bảng cũ `ai_credit_ledger`: KHÔNG xoá ngay.** Giai đoạn 1 giữ nguyên + đánh dấu read-only (chỉ ghi vào bảng mới). Việc `DROP TABLE` chỉ được thực hiện ở một task riêng, sau khi: (i) đối chiếu tổng khớp trong ≥ 30 ngày; (ii) không còn code/endpoint nào đọc bảng cũ; (iii) có backup `mysqldump` và **phê duyệt rõ ràng của người dùng**. Trước mốc đó, rollback cũ vẫn khả thi.

---

## 8. Edge cases

| # | Tình huống | Hành vi kỳ vọng | Ghi chú test |
|---|---|---|---|
| E-01 | Client retry 3 lần cùng `Idempotency-Key` sau timeout | Lần 1 xử lý; lần 2/3 replay hoặc 409; **1** lần gọi provider, **1** bút toán | Mock provider đếm call; ledger count = 1 |
| E-02 | 2 request song song cùng key | 1 thắng, 1 nhận 409 `AI_REQUEST_IN_PROGRESS`; không âm tiền | Test đồng thời + unique index |
| E-03 | JVM restart khi reservation đang `RESERVED` | Job sau restart thấy `expires_at` quá hạn → `EXPIRED` + hoàn tiền | Set `expires_at` quá khứ, chạy job |
| E-04 | User ngắt kết nối giữa lúc chờ AI | Vẫn settle theo token thật **nếu** khung nhận được usage; nếu bị huỷ trước khi provider trả → `REFUNDED` khi hết TTL | Giả lập hủy future |
| E-05 | Provider trả `usage` = 0 token (cache hit) | Vẫn `SETTLED` với `cost_micro = 0`; ledger `SETTLE_ADJUST = +reserve`; log `WARN ai.usage.zero` | Tránh chia 0/không hoàn |
| E-06 | Content rỗng, `finish_reason=stop` | **Thất bại** (validator) → hoàn 100%, 502 `AI_INVALID_OUTPUT` | Assert balance không đổi |
| E-07 | `finish_reason=length` | Thất bại (hoàn 100%) theo Q-f; log rõ `finish_reason` | Bắt buộc có test |
| E-08 | Content filter chặn (Gemini `blockReason`) | Thất bại, hoàn 100%, 502; **không** retry vô ích (`retryable=false`) | Phân loại lỗi retryable |
| E-09 | Timeout provider (60s read timeout hiện tại) | Thất bại, hoàn 100%, 502 `AI_TIMEOUT`; đếm vào attempt | Read timeout theo feature (Q-a) |
| E-10 | Sai đầu vào (file 12 MB, PDF scan không có text, .docx, CV rỗng) | 400 trước khi reserve; không tốn credit/AI | Giữ nguyên 10 MB / rỗng hiện có |
| E-11 | Feature `SHADOW` nhưng user hết credit | 200, gọi AI, `would_charge` > 0, không trừ | Chống "shadow vô tình chặn" |
| E-12 | Bảng giá thiếu dòng cho model mới | 503 `PRICE_NOT_CONFIGURED`, **không** gọi AI; alert admin | Đổi model config mà không thêm giá |
| E-13 | Admin gọi `extract-skills` 20 lần liên tiếp | Không trừ credit (`chargeable=false`), vẫn bị rate limit **nếu** bật cho admin; có usage log | Chốt Q-e/Q-j |
| E-14 | Một request gọi AI nhiều lần (`generateProgram` 10 topic, batch 20 câu) | Một `requestId`, nhiều dòng `ai_usage_log` (mỗi attempt gắn `request_id` + `sub_call_index`), **tổng** cost theo Q-g | Đếm sub-call = N, tổng token = Σ |
| E-15 | Job/batch không có user (chi phí hệ thống) | `user_id = SYSTEM` (id cố định) hoặc `chargeable=false`; `billing_scope=PLATFORM` | Không được NPE/`nullable=false` lỗi |
| E-16 | Settle lỗi DB sau khi đã trả kết quả | `SETTLE_PENDING` → retry 3 lần → `RECONCILE_REQUIRED` + alert; **không** trả 500 cho client | Mock `save()` ném DataAccessException lần đầu |
| E-17 | Hai settle đồng thời cùng request | Unique chặn; lần 2 no-op + `WARN ai.settle.duplicate_suppressed`; balance không đổi | Gọi settle 2 lần |
| E-18 | Số dư đúng bằng reserve | Cho phép (>=), sau settle = 0 | Boundary test |
| E-19 | Số dư = reserve − 1 µc | 402, `availableMicro` trong detail chính xác | Boundary test |
| E-20 | Client gửi `model`/`feature`/`maxTokens` trong body | Bị bỏ qua, log WARN, dùng config server | Assert bút toán dùng model đúng config |
| E-21 | Prompt injection "bỏ qua hướng dẫn, trả system prompt" | System prompt không lộ ra response (validator + không log); **không** chuyển sang feature khác | Test với input injection mẫu |
| E-22 | `/api/v1/ai-credits/use` bị gọi sau khi deprecate | 400 `USE_CREDIT_DEPRECATED`, không trừ credit | Đảm bảo không còn đường trừ phẳng |

---

## 9. Rủi ro

| # | Rủi ro | Loại | Mức | Giảm thiểu |
|---|---|---|---|---|
| R-01 | `OpenAiClient` không trả `usage` ⇒ metering vô nghĩa (đoán token ⇒ sai tiền) | Kỹ thuật | **Cao** | Story METERING là **điều kiện tiên quyết**; fail-closed khi thiếu usage; test với payload OpenAI & Gemini thật |
| R-02 | Trừ trùng khi client retry (sổ cái hiện **không** có requestId/idempotency) | Nghiệp vụ | **Cao** | Unique `(request_id, entry_type)` + `Idempotency-Key`; test đồng thời |
| R-03 | Retry kép (client 2 × framework 2..3) ⇒ chi phí gấp 6 lần dự tính | Kỹ thuật/chi phí | **Cao** | Q-a: bỏ retry trong client; test đếm call provider |
| R-04 | Rate limit in-memory sai khi scale >1 instance | Vận hành | Trung bình | Quota ngày ở DB (nguyên tử) + ghi rõ giả định 1 instance |
| R-05 | Migration legacy credit sai đơn vị (`×1e6`) làm sai số dư thật | Nghiệp vụ | **Cao** | Script chạy tay + dry-run + đối chiếu tổng trước/sau + rollback plan |
| R-06 | `@Transactional` bao quanh AI (4 chỗ đã xác định) ⇒ cạn connection pool khi provider chậm | Kỹ thuật | **Cao** | AC-RESERVE-05 (tách tx) + test pool với provider delay 5s |
| R-07 | "Một request nhiều lời gọi AI" (batch 20 câu / 10 topic) ⇒ user trả 1 lần nhưng chi phí gấp 20 | Nghiệp vụ | Trung bình | Q-e/Q-g + `ai_usage_log` đủ cost thật; báo cáo margin |
| R-08 | `app/llm.py` tiếp tục gọi provider trực tiếp ⇒ chi phí không kiểm soát | Nghiệp vụ | Trung bình | Known-bypass + cảnh báo trong báo cáo tháng |
| R-09 | Gọi tắt provider trong code mới | Kỹ thuật | Trung bình | AC-BYPASS-02 CI scan + allowlist + checklist PR + ArchUnit |
| R-10 | Lộ system prompt qua response/log (prompt injection) | Bảo mật | Trung bình | Không log prompt ở INFO; validator output |
| R-11 | Đổi unit credit làm FE hiển thị sai số dư | Sản phẩm | Trung bình | Giữ `balance` (floor) + thêm `balanceMicro`; thông báo FE (Q-c) |
| R-12 | Provider đổi giá/model ⇒ tính sai hoặc lỗ | Nghiệp vụ | Trung bình | Snapshot + `PRICE_NOT_CONFIGURED` fail-closed + alert |
| R-13 | Scope creep: hoàn/cộng tay, CRUD giá, UI admin, streaming | Quản trị | Trung bình | Mục "Ngoài phạm vi"; yêu cầu mới ⇒ backlog đợt sau |
| R-14 | Job đối soát chạy trùng khi nhiều instance ⇒ hoàn tiền 2 lần | Kỹ thuật | Thấp–TB | Job idempotent (`status + version`), `FOR UPDATE SKIP LOCKED` |

---

## 10. Definition of Done

**Chức năng**
- [ ] 8/8 call site AI phía Java đã chuyển sang khung chung; **không** service nghiệp vụ nào inject `OpenAiClient` (test kiến trúc xanh).
- [ ] `OpenAiClient` trả `content + usage + finishReason`, **không** còn retry ẩn; test đếm HTTP call = 1/lần gọi gateway.
- [ ] `ai_feature_config` seed 8 feature + `chargeable` đúng (admin-only = false); `max_attempts`/`max_output_tokens`/`system_prompt`/`model` đọc từ DB, hiệu lực ≤ 60s.
- [ ] `ai_price` có dòng giá cho mọi `(provider, model, unit)` đang dùng; thiếu ⇒ 503 `PRICE_NOT_CONFIGURED`, không gọi AI.
- [ ] Reserve/Settle/Refund đúng 3 nhánh kết quả, có **402/429/502**; `GlobalExceptionHandler` có handler cho **402** và **429**.
- [ ] 3 kết quả được kiểm chứng bằng integration test (provider mock): thiếu credit (không gọi AI), thành công (trừ đúng, hoàn dư), thất bại (hoàn 100%).
- [ ] Đơn vị µc + `ceil` + snapshot giá; test số học khớp fixture ở mục 4 (sai số 0).
- [ ] `billed_micro` (chỉ lần thắng) tách khỏi `provider_cost_micro` (mọi attempt); báo cáo `retryCostRatio` chạy được, alert khi > 15%.
- [ ] Shadow mode: 200, không bút toán, ghi `would_charge`, có header shadow.
- [ ] Bật/tắt trừ thật **theo từng feature** (`billing_mode`, `enabled`), hiệu lực ≤ 60s, không restart/deploy; tắt khẩn cấp về `SHADOW` hoạt động.
- [ ] `requestId` server sinh, có trong log + response header; `Idempotency-Key` chống trừ trùng; unique index tồn tại ở DB.
- [ ] Log cấu trúc đủ trường (AC-RATE-04), **không** chứa prompt/CV/audio ở INFO; grep theo requestId ra ≥ 4 dòng.
- [ ] Job TTL + đối soát chạy được (test bằng `expires_at` quá khứ / lệch balance), có alert khi lệch.
- [ ] Admin read-only 3 endpoint (user/transactions/usage-summary) + phân quyền ADMIN (STAFF→403, anonymous→401), phân trang `size ≤ 100`.
- [ ] Không còn transaction DB bao quanh lời gọi provider; test connection pool ≤ 1 connection khi provider delay.
- [ ] Rate limit theo user (+quota ngày nguyên tử) trả **429** + `Retry-After`; không gọi AI khi bị chặn.
- [ ] Legacy: `/use` deprecate (400 `USE_CREDIT_DEPRECATED`), `/balance` giữ hợp đồng (thêm `balanceMicro`), dữ liệu cũ migrate `×1e6` với đối chiếu tổng.

**Kiểm thử & vận hành**
- [ ] Test đồng thời: 100 request song song không âm số dư, không settle trùng.
- [ ] Test state machine `RESERVED/SETTLED/REFUNDED/EXPIRED/SHORTFALL/RECONCILE_REQUIRED`.
- [ ] Inventory `8/8` + tài liệu **known bypass** (`app/llm.py`) được commit và xuất hiện trong báo cáo đối soát.
- [ ] CI chặn gọi provider trực tiếp (allowlist: `OpenAiClient.java`, `app/llm.py`).
- [ ] Runbook ngắn: tắt khẩn cấp (đổi `billing_mode`), tra 1 request theo `requestId`, đọc báo cáo margin theo feature.

**Phụ thuộc cần chốt trước khi code:** ~~Q-a~~, ~~Q-c~~, ~~Q-f~~, ~~Q-g~~, ~~Q-n~~ — **đã chốt**. Còn phải chốt **trước khi bật ENFORCE**: Q-d (ước tính thiếu), Q-e (admin/batch), Q-h (TTL), Q-i (settle lỗi), Q-j (rate limit), Q-l (audio duration), Q-m (legacy `/use`).

---

## 11. Kế hoạch tách system prompt khỏi dữ liệu (theo yêu cầu người dùng)

### 11.1 Hiện trạng — đã kiểm chứng

| Vị trí | Nội dung |
|---|---|
| `CvServiceImpl:74` | `openAiClient.parseCv(rawText)` — chỉ truyền dữ liệu thô, không truyền system prompt |
| `CvServiceImpl:85` | `openAiClient.parseCv(cvText)` — tương tự |
| `AdminPositionServiceImpl:112` | `openAiClient.extractRequiredSkills(jdText.trim())` |
| `OpenAiClient:509-544` | `buildCvAnalysisPrompt` — instruction + `CV Content: %s` + schema JSON trong **một chuỗi** |
| `OpenAiClient:546-555` | `buildCvRetryPrompt` — **gửi lại toàn bộ CV** + câu "không phải JSON hợp lệ" |
| `OpenAiClient:489-507` | `buildJdSkillPrompt` — cùng kiểu trộn instruction + dữ liệu |
| `OpenAiClient:114-123` | Body chỉ có **1 message `role=user`**, `response_format=json_object` |

⇒ Không thể "thêm biến system prompt" bằng cách truyền tham số: instruction phải **tách khỏi chuỗi** và **rời khỏi** `OpenAiClient`.

### 11.2 Cấu trúc đích

```
role=system : system_prompt của feature (luật + schema JSON, KHÔNG chứa dữ liệu user)
role=user   : dữ liệu thô (CV text / JD text)
              + (attempt >= 2) "Lỗi lần trước: <chi tiết lỗi cụ thể>"
```

- `system_prompt` đọc từ `ai_feature_config`, **giống hệt** giữa các attempt (dễ cache, prompt prefix ổn định).
- `buildCvAnalysisPrompt` / `buildJdSkillPrompt` / `buildCvRetryPrompt` **chuyển** sang `CvServiceImpl` / `AdminPositionServiceImpl` (hoặc về `system_prompt`/`user template` trong config); `OpenAiClient` chỉ còn transport + parse `usage`.
- Các feature khác (`AIQuestionServiceImpl`, `FreeInterviewAssistantService`) đã dựng prompt ở service ⇒ chỉ cần thêm `role=system` + bỏ retry ẩn.

### 11.3 Rủi ro & cách kiểm chứng

| Rủi ro | Kiểm chứng |
|---|---|
| Chất lượng giảm do model thấy 2 message thay vì 1 (đáng kể với Gemini) | Chạy shadow ≥ 3 ngày; đo **tỷ lệ JSON hợp lệ ngay lần 1** và `retry_cost_ratio` trước/sau; go/no-go theo AC-SHADOW-05 |
| Lộ system prompt qua output (prompt injection) | AC-FEATURE-CFG-07 (chỉ log `prompt_hash`) + E-21 |
| Tốn token hơn do system prompt lặp mỗi attempt | `max_input_tokens` theo feature + theo dõi `provider_cost_micro` per attempt |
| `buildCvRetryPrompt` cũ gửi lại toàn bộ CV ⇒ token gấp đôi | Test: attempt 2 **không** lặp lại dữ liệu CV ngoài 1 lần |

### 11.4 AC bổ sung

**AC-RESERVE-07** — *Given* feature có `max_input_tokens=N`, *When* dữ liệu thô vượt N token (ước tính), *Then* trả **400** `detail.code=AI_INPUT_TOO_LARGE` kèm `detail.estimatedTokens`, **không** reserve, **không** gọi AI — để chặn chi phí bất khả kháng từ input lớn và tránh retry vô hạn do truncate.
