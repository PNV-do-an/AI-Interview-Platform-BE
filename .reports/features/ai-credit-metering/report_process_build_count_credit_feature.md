# Báo cáo tiến độ — AI Credit Metering

- Type: feature
- Branch: `feature/ai-credit-metering`
- Slug: `ai-credit-metering`
- Ngày: 2026-12-04
- Trạng thái: **In Progress** (M1, M2a, M2b-1 xong; M2b-2 → M5 còn lại)

## 0. Tình trạng repo ngay lúc này

| Hạng mục | Trạng thái |
|---|---|
| 4 commit đầu | đã push lên `origin/feature/ai-credit-metering` (tip `1cdade5`) |
| Working tree | sạch, đang ở nhánh feature |
| Build/test tip | 412 test / 0 fail (harness, chưa chạy full `mvn test`) |
| **Cảnh báo** | `dev` đã đi trước 5 commit trong lúc làm → xem mục 6.1 |

## 1. Đường làm việc (luồng 1 request AI)

```
HTTP request
  │
  ├─ RequestIdFilter ................ sinh requestId (UUID), MDC + header X-Request-Id
  │
  ├─ Controller ..................... mỏng: gọi service, set header X-AI-Credits-*
  │
  └─ Feature service (CvServiceImpl, AdminPositionServiceImpl, ...)
        │  validate input (file, size, non-empty) -> 400 trước khi tốn tiền
        │
        └─ AiExecutionTemplate.execute(featureCode, input, requestId, idempotencyKey)
              1. AiFeatureConfigService  đọc config (cache 60s): model, prompt, max tokens, maxAttempts, billingMode
              2. AiRateLimiter           20 req/phút/user/feature -> 429 AI_RATE_LIMITED
              3. billingMode OFF -> 503 | SHADOW -> chạy, chỉ log, không ghi sổ
              4. AiPricingService        estimateReserveMicro (FIXED / METERED, ceil tại µc)
              5. CreditLedgerService     checkMonthlyCap -> 429 | reserve() [tx ngắn #1, khoá bi quan]
              6. vòng attempt 1..maxAttempts   ← KHÔNG nằm trong @Transactional
                   handler.buildRequest(input, feedback)
                   OpenAiClient.complete()  1 lần gọi provider, trả content + usage + finishReason
                   handler.parse()          validate schema
                   thất bại -> feedback cụ thể -> attempt sau
              7. CreditLedgerService     settle() lần thắng  [tx ngắn #2]  |  refund() nếu mọi attempt lỗi
              8. AiUsageLogService       ghi 1 dòng / attempt (REQUIRES_NEW): providerCost vs billed
        │
        └─ AiExecutionResult -> controller set header, trả body ApiResponse như cũ
```

Điểm bất biến: **không** service nghiệp vụ nào được gọi `OpenAiClient` trực tiếp; **không** `@Transactional` nào bao quanh lời gọi AI; `billed` chỉ tính attempt tạo ra kết quả.

## 2. File tham gia và vai trò

### 2.1 Transport (cổng AI duy nhất)

| File | Vai trò |
|---|---|
| `service/infra/OpenAiClient.java` | gọi provider (OpenAI-compatible + Gemini + whisper). `complete()` = **1 lần gọi**, trả `usage` + `finishReason`. 6 method `chat*` cũ còn `@Deprecated(forRemoval)` cho call site chưa chuyển |
| `service/ai/credit/model/AiCompletionRequest.java` | input: systemPrompt, userPrompt, model, maxOutputTokens, temperature, responseFormat |
| `service/ai/credit/model/AiResponse.java` / `AiUsage.java` | output + token usage |

### 2.2 Điều phối

| File | Vai trò |
|---|---|
| `service/ai/credit/AiExecutionTemplate.java` | **nơi duy nhất** điều phối: config → rate limit → reserve → AI + retry → validate → settle/refund → log |
| `service/ai/credit/AiFeatureHandler.java` | hợp đồng mỗi chức năng: `featureCode()`, `buildRequest(input, feedback)`, `parse(response)` |
| `service/ai/credit/AiResponseValidator.java` | phát hiện truncated / content-blocked / JSON hỏng, bóc code fence |
| `service/ai/credit/AiFeatureConfigService.java` | đọc `ai_feature_config`, cache 60s, `normalizeMode` (lạ ⇒ SHADOW) |
| `service/ai/credit/AiRateLimiter.java` | sliding window in-memory 20/phút/user/feature |
| `service/ai/credit/AiUsageLogService.java` | ghi `ai_usage_log` mỗi attempt, `REQUIRES_NEW`, lỗi log không làm hỏng request |

### 2.3 Tiền và giá

| File | Vai trò |
|---|---|
| `service/ai/credit/AiPricingService.java` | resolve giá hiệu lực, `estimateReserveMicro`, `computeProviderCostMicro` (mọi attempt), `computeBilledMicro` (attempt thắng), snapshot JSON, cache 60s |
| `service/ai/credit/CreditLedgerService.java` | `grantMonthly` (20 credit/tháng, idempotent), `reserve` (grant trước → số dư mua, tôn trọng cap 200), `settle` (net adjust), `refund`, `expireReservations`, khoá bi quan, bất biến `SUM(amount)=balance` và `balance >= 0` |
| `config/AiCreditProperties.java` | `ai.credit.*` (grant, cap, TTL 120s, cache 60s, rate limit, maintenance) |

### 2.4 Dữ liệu

| File | Vai trò |
|---|---|
| `model/entity/AiFeatureConfig.java` | cấu hình từng chức năng (model, prompt, giới hạn token, maxAttempts, billingMode OFF/SHADOW/ENFORCE, chargeable) |
| `model/entity/AiPrice.java` | đơn giá theo `(provider, model, unit, effectiveFrom)`; unit = TEXT_INPUT / TEXT_OUTPUT / AUDIO_SECOND / FIXED_REQUEST |
| `model/entity/AiCreditBalance.java` | số dư µc + `@Version` |
| `model/entity/AiCreditPeriod.java` | kỳ tháng: grant, đã dùng grant, đã dùng số dư mua |
| `model/entity/AiCreditTx.java` | sổ cái: requestId, idempotencyKey, entryType, amount, balanceAfter, status, priceSnapshot, expiresAt |
| `model/entity/AiUsageLog.java` | log từng attempt: token, providerCost, billed, wouldCharge, outcome, finishReason, mode |
| `model/repository/Ai*Repository.java` | 6 repo; `AiCreditBalanceRepository.findByUserIdForUpdate` = `PESSIMISTIC_WRITE` |
| `db/migration/V12__ai_credit_metering.sql` | DDL + seed 8 feature + seed giá tạm + seed system prompt |

### 2.5 Chức năng đã chuyển

| File | Vai trò |
|---|---|
| `service/ai/credit/handler/ScanCvTextHandler.java` / `ScanCvUploadHandler.java` | `SCAN_CV_TEXT`, `SCAN_CV_UPLOAD`; prompt chuyển từ `OpenAiClient` sang, giữ nguyên luật validate CV cũ |
| `service/ai/credit/handler/CvScanHandlerSupport.java` | system prompt + parse/validate JSON CV dùng chung |
| `service/ai/credit/handler/ExtractJdSkillsHandler.java` | `EXTRACT_JD_SKILLS` → `List<String>` |
| `service/document/impl/CvServiceImpl.java` + `CvPersistService.java` | bỏ gọi AI trực tiếp; AI ngoài transaction, ghi DB trong bean `@Transactional` riêng |
| `service/admin/impl/AdminPositionServiceImpl.java` + `AdminPositionPersistService.java` | như trên cho tạo/sửa JD (feature `chargeable=false`) |
| `controller/document/CvController.java`, `controller/admin/AdminPositionController.java` | set `X-AI-Credits-*`, body giữ nguyên |

### 2.6 Hạ tầng chung

| File | Vai trò |
|---|---|
| `common/RequestIdFilter.java` | requestId server-side (UUID) vào MDC + `X-Request-Id`; chạy trước filter bảo mật |
| `common/AiCreditHeaders.java` | set header `X-AI-Credits-Charged/Reserved/Balance`, `X-AI-Price-Version`, `X-AI-Credits-Shadow` |
| `common/exception/Ai*.java` (8 class) | lỗi nghiệp vụ AI: insufficient, cap, rate limit, disabled, unpriced, invalid output, upstream, input too large |
| `common/exception/GlobalExceptionHandler.java` | map **402 / 429 / 502 / 503 / 400** + `detail.code` + `requestId`; 429 set `Retry-After` |
| `security/jwt/JwtSecurityConfig.java` | đăng ký `RequestIdFilter` trước auth |
| `service/ai/credit/AiCreditMaintenanceJob.java` | job 60s hoàn reservation quá TTL |
| `scripts/testcheck/run-credit-tests.ps1` | chạy bộ test credit (harness, vì Maven wrapper hỏng trên máy này) |

## 3. Đã xây dựng tới đâu

| Mốc | Nội dung | Trạng thái | Bằng chứng |
|---|---|---|---|
| M1 | transport usage, 6 bảng, pricing, ledger | DONE | 19 test |
| M2a | execution template, 402/429/502/503, requestId, job TTL, rate limit, shadow | DONE | 32 test |
| M2b-1 | chuyển 3 call site CV/JD, tách transaction, header credit | DONE | 412 test toàn bộ |
| M2b-2 | study + interview (5 chức năng, batch 20 câu) | **chưa làm** | — |
| M3 | shadow mode thật, admin read-only, đối soát, metric `retryCostRatio` | chưa làm | — |
| M4 | admin sửa giá (US-13), 429 hạn mức tháng đầy đủ (US-12) | chưa làm | — |
| M5 | migrate legacy, deprecate `/use`, ArchUnit chặn gọi provider trực tiếp | chưa làm | — |

## 4. Những chú ý (đang mở)

| # | Vấn đề | Ảnh hưởng | Hướng xử lý |
|---|---|---|---|
| 1 | **`dev` đã đi trước**, có `V12..V15` | file `V12__ai_credit_metering.sql` **trùng số** với `V12__payos_wallet_tx_type.sql` | rebase lên `dev`, đổi tên thành **V16** |
| 2 | `dev` đổi sang **Flyway enabled + `ddl-auto: validate`** | nhánh ta vẫn là `flyway: false` + `ddl-auto: update`; entity mới sẽ **không** tự tạo bảng và boot sẽ fail `validate` nếu DDL lệch | sau rebase: chạy migration thật, đối chiếu từng cột entity ↔ DDL |
| 3 | 2 commit giữa không build độc lập | `717eade`/`b5f71da` lỗi nếu checkout riêng vì `OpenAiClient` bị sửa ở 2 mốc | chỉ cần build ở tip; hoặc gộp M1–M2b thành 1 commit |
| 4 | File CV ghi xuống disk **trước** khi reserve | 402/429 để lại file mồ côi | ghi sau settle hoặc dọn theo TTL (M2b-2) |
| 5 | Batch 20 lần gọi (`STUDY_GENERATE_QUESTIONS`) | rate limit 20/phút sẽ chặn chính batch; `subCallIndex` cứng = 0 | 1 request = 1 lượt rate limit, nhiều sub-call log riêng (M2b-2) |
| 6 | `Idempotency-Key` chưa validate 8–64 ký tự, chưa có replay 200/409 | client retry có thể tạo 2 request khác nhau | M2b-2 + AC-IDEMP-02/03 |
| 7 | Giá trong seed là **giá tạm** (1 credit/lần, token 150/600 µc) | chưa phản ánh giá thật | admin chỉnh qua API ở M4; luôn đối chiếu `provider_cost_micro` |
| 8 | Rate limiter là in-memory | chỉ đúng 1 instance | chấp nhận (project không có Redis); ghi nhận R-04 |
| 9 | Mã lỗi khi hết attempt: `AI_UPSTREAM_FAILED` + `detail.causeCode=AI_INVALID_OUTPUT` | FE/ops cần biết bám mã nào | chốt: bám `detail.code` chính, `causeCode` để chẩn đoán |
| 10 | Chưa chạy full `mvn test` (wrapper hỏng trên máy) | chưa có tín hiệu từ `@SpringBootTest`/Testcontainers | bắt buộc chạy trên CI trước khi merge |
| 11 | Legacy `/api/v1/ai-credits/use` vẫn mở | user tự trừ 1 credit không qua khung | chặn ở M5 (trả 400 `USE_CREDIT_DEPRECATED`) |
| 12 | Python `app/llm.py` (avatar) nằm ngoài khung | chi phí AI không được đo | ngoài phạm vi, ghi nhận là đường lọt |

## 5. Lệnh build/test

```powershell
# Maven wrapper hỏng trên máy này -> dùng harness
./scripts/testcheck/rebuild-main.ps1 -SourceList '<danh sách file main>'
./scripts/testcheck/run-credit-tests.ps1     # 48/48
./scripts/testcheck/run-extra-tests.ps1      # 47/47
./scripts/testcheck/run-core-tests.ps1       # 124/124
./scripts/testcheck/run-auth-tests.ps1       # 104/104
./scripts/testcheck/run-security-tests.ps1   # 89/89
```

## 6. Commit

| Commit | Nội dung |
|---|---|
| `167dbed` | docs(credit): acceptance criteria |
| `717eade` | feat(credit): ledger + pricing + usage-aware transport |
| `b5f71da` | feat(credit): execution template + HTTP error mapping + TTL job |
| `1cdade5` | feat(credit): route CV scan + JD skill extraction |

### 6.1 Việc cần làm ngay trước khi code tiếp

1. **Rebase `feature/ai-credit-metering` lên `origin/dev`** (dev đã có V12–V15 + payOS credit + `ddl-auto: validate`).
2. Đổi `V12__ai_credit_metering.sql` → **`V16__ai_credit_metering.sql`**.
3. Kiểm tra 6 entity mới khớp DDL (kiểu cột, unique key, `@Version`) để `ddl-auto=validate` không fail khi boot.
4. Chạy lại 412 test + boot thử với Flyway bật.
