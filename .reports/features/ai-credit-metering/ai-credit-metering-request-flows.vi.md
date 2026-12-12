# AI Credit Metering – Luồng Request

- Feature: AI Credit Metering
- Nhánh tham chiếu: `feature/ai-credit-metering` / `dev`
- Ngày: 2026-12-08
- Mục đích: mô tả toàn bộ vòng đời request, đơn vị credit, ledger, pricing, replay, migration và các nhánh lỗi.

## 1. Ý tưởng chính

Hệ thống tách thành ba khái niệm:

1. `ai_credit_balance.balance_micro`: số dư credit có thể sử dụng.
2. `ai_credit_period`: grant theo tháng, credit đã dùng, credit đang giữ, grant đã hết hạn.
3. `ai_credit_tx`: ledger ghi grant, reserve, usage, refund, expiry, shortfall, purchase và payload replay.

Quy ước: `1 credit = 1.000.000 micro-credit`.

Luồng AI chung được điều phối bởi [`AiExecutionTemplate`](../../../src/main/java/com/aiinterview/platform/service/ai/credit/AiExecutionTemplate.java). Transaction database chỉ bao quanh các bước reserve/settle; provider được gọi ngoài transaction để không giữ connection DB trong thời gian chờ AI.

## 2. Các điểm bắt đầu của request

### API credit của user

Được triển khai trong [`AiCreditController`](../../../src/main/java/com/aiinterview/platform/controller/payment/AiCreditController.java):

| Endpoint | Chức năng | Ảnh hưởng credit |
|---|---|---|
| `GET /api/v1/ai-credits/balance` | Đọc balance và usage hôm nay | Chạy migration legacy trước, sau đó đọc balance |
| `GET /api/v1/ai-credits/packages` | Liệt kê package đang active | Không thay đổi credit |
| `POST /api/v1/ai-credits/purchase/{packageId}` | Mua package | Trừ wallet và cộng credit trong một transaction |
| `POST /api/v1/ai-credits/use` | API cũ | Luôn trả `400 USE_CREDIT_DEPRECATED` |

### API AI

Các endpoint free interview nằm trong [`FreeInterviewAssistantController`](../../../src/main/java/com/aiinterview/platform/controller/ai/FreeInterviewAssistantController.java):

| Endpoint | Feature code | Kết quả |
|---|---|---|
| `POST /api/v1/ai-interview/question` | `AI_INTERVIEW_QUESTION` | Câu hỏi phỏng vấn dạng JSON |
| `POST /api/v1/ai-interview/transcribe` | `AI_INTERVIEW_TRANSCRIBE` | Nội dung chuyển từ audio |
| `POST /api/v1/ai-interview/evaluate` | `AI_INTERVIEW_EVALUATE` | Kết quả đánh giá rubric |

Các call site khác:

- Upload và parse CV trong [`CvServiceImpl`](../../../src/main/java/com/aiinterview/platform/service/document/impl/CvServiceImpl.java).
- Sinh/đánh giá câu hỏi học tập trong [`AIQuestionServiceImpl`](../../../src/main/java/com/aiinterview/platform/service/interview/impl/AIQuestionServiceImpl.java).
- Trích xuất skill từ JD trong [`AdminPositionServiceImpl`](../../../src/main/java/com/aiinterview/platform/service/admin/impl/AdminPositionServiceImpl.java).

API quản lý giá của admin nằm trong [`AdminAiPricingController`](../../../src/main/java/com/aiinterview/platform/controller/admin/AdminAiPricingController.java):

`GET/POST /api/v1/admin/ai-pricing`, `PUT /api/v1/admin/ai-pricing/{id}`, `DELETE /api/v1/admin/ai-pricing/{id}`.

## 3. Luồng AI request chung

```text
HTTP request
   |
   v
Controller xác thực + parse request
   |
   v
Feature service tạo input và đọc request/idempotency headers
   |
   v
AiExecutionTemplate
   |-- validate idempotency key
   |-- đọc feature config
   |-- reject feature disabled/OFF
   |-- replay request đã hoàn tất nếu có
   |-- rate limit
   |-- resolve pricing và tạo snapshot
   |-- build request từ server config
   |-- kiểm tra kích thước input
   |-- reserve credit nếu ENFORCE + chargeable
   |-- gọi provider ngoài transaction
   |-- validate usage/content/schema
   |-- retry khi được cấu hình và cần thiết
   |-- chạy finalizer cho CV/result nếu có
   |-- settle một lần và lưu response payload
   |-- ghi usage log
   |
   v
Kết quả typed trả về controller
```

### Bước 1: định danh request

- `RequestIdFilter` cung cấp request ID.
- `AiCreditHeaders` đọc request ID và `Idempotency-Key`.
- Nếu thiếu request ID, hệ thống tạo UUID.
- Key dài hơn 120 ký tự bị từ chối.
- Key lưu trong DB được hash theo user và nghiệp vụ bởi [`ScopedIdempotencyKey`](../../../src/main/java/com/aiinterview/platform/service/ai/credit/ScopedIdempotencyKey.java).

Nhờ vậy hệ thống tránh được:

- user A replay kết quả của user B;
- AI request đụng key với purchase;
- dùng lại purchase key cho package khác mà vẫn báo thành công.

### Bước 2: feature configuration

[`AiFeatureConfigService`](../../../src/main/java/com/aiinterview/platform/service/ai/credit/AiFeatureConfigService.java) là nguồn cấu hình server cho:

- enabled/disabled;
- billing mode: `OFF`, `SHADOW`, `ENFORCE`;
- billing type: `FIXED`, `METERED`;
- provider/model;
- giới hạn input/output;
- retry và giới hạn tháng.

Feature disabled hoặc `OFF` sẽ dừng trước khi gọi provider.

### Bước 3: replay kết quả đã hoàn tất

Với user đã đăng nhập và có idempotency key:

1. Tìm transaction `RESERVE` đã hoàn tất của user.
2. Kiểm tra có `response_payload`.
3. Deserialize lại `AiResponse` cũ.
4. Đưa qua parser hiện tại của handler.
5. Trả `AiExecutionResult.idempotentReplay = true`.
6. Không rate-limit, không reserve, không gọi provider và không settle lần nữa.

Request đang chạy chưa có payload sẽ không replay; reservation path trả conflict.

### Bước 4: rate limit và pricing

Rate limit chạy trước mọi thay đổi credit. Sau đó [`AiPricingService`](../../../src/main/java/com/aiinterview/platform/service/ai/credit/AiPricingService.java) resolve giá.

#### FIXED pricing

1. Đọc `AiFeatureConfig.priceKey`.
2. Bỏ prefix `FIXED:` nếu có.
3. Tìm `AiPrice(provider = internal, model = priceKey, unit = FIXED_REQUEST)`.
4. Fixed price là số credit user phải trả.
5. Provider token cost bằng 0 với loại này.

Ví dụ: feature key `SCAN_CV_UPLOAD` tìm dòng giá có model/key là `SCAN_CV_UPLOAD`, không tìm model `FIXED:SCAN_CV_UPLOAD`.

#### METERED pricing

- Text dùng `TEXT_INPUT` và `TEXT_OUTPUT` theo provider/model.
- Audio dùng `AUDIO_SECOND`.
- Thiếu giá hoặc giá âm thì fail closed trước provider.
- Price ID và rate được lưu trong `price_snapshot`.

### Bước 5: tạo và kiểm tra input

Handler tạo dữ liệu thô, nhưng template ghi đè các field do server kiểm soát:

- provider;
- model;
- system prompt nếu đã cấu hình;
- giới hạn output token;
- temperature;
- JSON response format.

Input quá lớn bị từ chối trước reserve và provider call.

## 4. Luồng reserve

Reserve chỉ chạy khi:

- billing mode là `ENFORCE`;
- feature có tính phí;
- có authenticated user;
- số reserve ước tính lớn hơn 0.

Trình tự:

1. Ước tính reserve từ request đầu tiên.
2. Kiểm tra monthly paid-credit cap.
3. Đảm bảo period tháng hiện tại tồn tại.
4. Migrate legacy trước khi thay đổi balance.
5. Lock dòng `ai_credit_balance` của user.
6. Kiểm tra balance khả dụng.
7. Phân bổ grant trước, paid credit sau.
8. Tăng `grant_held_micro` và/hoặc `paid_held_micro`.
9. Tạo một transaction `RESERVE` chứa period và allocation snapshot.

Nếu thiếu balance hoặc vượt cap, provider không được gọi.

## 5. Luồng provider và validation

Provider được gọi qua [`OpenAiClient`](../../../src/main/java/com/aiinterview/platform/service/infra/OpenAiClient.java).

Mỗi attempt:

1. Gọi provider.
2. Parse response và usage.
3. Từ chối thiếu usage với request metered.
4. Từ chối content bị block và không retry trường hợp này.
5. Retry output bị truncate hoặc JSON không hợp lệ nếu còn retry budget.
6. Đưa lỗi validation vào prompt attempt tiếp theo.
7. Cộng provider cost của tất cả attempt.
8. Chỉ kết quả hợp lệ cuối cùng được dùng làm kết quả tính phí user.

Tối ưu toàn bộ retry transport legacy vẫn là follow-up. Template kiểm soát retry theo feature, nhưng một số retry cũ trong provider client vẫn có thể tồn tại.

## 6. Luồng success và settlement

Khi kết quả hợp lệ:

1. CV chạy finalizer để persistence thành công trước khi charge.
2. Tính user charge theo attempt thắng.
3. Tính provider cost độc lập theo tất cả attempt.
4. Ghi usage log.
5. Serialize response vào `response_payload`.
6. Lock reservation bằng `PESSIMISTIC_WRITE`.
7. Release phần credit held chưa dùng.
8. Chuyển phần đã charge từ held sang used, grant trước rồi paid.
9. Tạo ledger settlement/usage.
10. Lưu balance sau giao dịch và trả typed result.

Với `SHADOW`, hệ thống có thể tính `wouldChargeMicro` và ghi log nhưng không reserve hoặc trừ credit user.

## 7. Luồng lỗi, refund, expiry và shortfall

### Provider hoặc validation lỗi sau reserve

Template gọi `CreditLedgerService.refund(requestId)`:

- trả lại grant/paid đang held;
- không finalize charge;
- refund có tính idempotent;
- giữ nguyên lỗi provider/validation gốc.

### Chi phí thật nhỏ hơn reserve

- Chỉ charge chi phí của attempt thắng.
- Release phần chênh lệch reserve và billed.
- Ledger sum vẫn bằng balance.

### Chi phí thật vượt balance

- Balance không bao giờ âm.
- Chỉ trừ phần balance còn lại.
- Phần thiếu được ghi thành `SHORTFALL`.

### Reservation hết hạn

[`AiCreditMaintenanceJob`](../../../src/main/java/com/aiinterview/platform/service/ai/credit/AiCreditMaintenanceJob.java) quét các row `RESERVED` hết hạn, release credit held và tạo terminal ledger transition idempotent.

### Race condition khi settle

Reserve, settle, refund và expire lock balance/reservation. Transition terminal thứ hai trở thành no-op hoặc conflict, tránh release hoặc charge hai lần.

## 8. Luồng mua credit

Được triển khai trong [`AiCreditServiceImpl`](../../../src/main/java/com/aiinterview/platform/service/payment/impl/AiCreditServiceImpl.java):

```text
POST /ai-credits/purchase/{packageId}
   |
   |-- validate Idempotency-Key
   |-- tìm purchase cùng user/key/package
   |-- conflict nếu key thuộc package khác
   |-- đọc package active
   |-- tính giá wallet sau discount
   |-- ensure monthly period
   |-- trừ wallet bằng purchase key đã scope theo user
   |-- cộng credit vào ai_credit_balance
   |-- ghi PURCHASE ledger
   v
success
```

Wallet debit và credit ledger chạy trong cùng purchase transaction. Gửi lại cùng key không cộng credit lần hai.

## 9. Luồng balance và migration legacy

Balance request gọi [`LegacyAiCreditMigrationService`](../../../src/main/java/com/aiinterview/platform/service/ai/credit/LegacyAiCreditMigrationService.java) trước khi đọc balance mới.

Trình tự migration:

1. Lock user.
2. Lock/đọc balance mới.
3. Đọc legacy ledger/usage.
4. Tính tổng signed amount.
5. Tạo entry `LEGACY_MIGRATION` deterministic cho từng row cũ.
6. Cộng đúng số micro-credit vào balance mới.
7. Tạo cutover marker kể cả khi không có dữ liệu cũ.
8. Nếu chạy lại, kiểm tra row cũ không đổi và không duplicate entry.

Bảng legacy được giữ lại để audit. Endpoint `/use` cũ trả `400 USE_CREDIT_DEPRECATED` và không mutate ledger cũ.

## 10. Các luồng CV

### Upload CV

1. Validate target position, file type và giới hạn 10 MB.
2. Extract text.
3. Lưu file vật lý.
4. Gọi template với `SCAN_CV_UPLOAD`.
5. Parse kết quả.
6. Persist CV/skills trong success finalizer.
7. Chỉ settle sau khi persistence thành công.
8. Xóa file upload nếu bước sau bị lỗi.

### Parse CV text

1. Validate text không rỗng và target position.
2. Gọi template với `SCAN_CV_TEXT`.
3. Persist CV trong success finalizer.
4. Chỉ settle sau khi persistence thành công.

## 11. Luồng admin pricing

Admin dùng [`AdminAiPricingController`](../../../src/main/java/com/aiinterview/platform/controller/admin/AdminAiPricingController.java) để:

- list giá theo provider/model/unit;
- tạo giá với unit, micro-price không âm và `effectiveFrom` hợp lệ;
- update giá;
- delete giá;
- clear in-memory pricing cache sau mutation.

Tất cả endpoint yêu cầu role `ADMIN`.

## 12. Entity và đơn vị trong ledger

| Event | Table | Ảnh hưởng balance |
|---|---|---:|
| Monthly grant | `ai_credit_tx` + `ai_credit_period` | tăng |
| Package purchase | `ai_credit_tx` + `ai_credit_balance` | tăng |
| Reserve | `ai_credit_tx` + held fields | giữ tạm |
| Successful usage | `ai_credit_tx` + used fields | charge cuối |
| Refund | `ai_credit_tx` + release held | hoàn phần giữ |
| Expiry | `ai_credit_tx` + period fields | release phần giữ |
| Shortfall | `ai_credit_tx` | không trừ thêm, ghi phần thiếu |
| Replay | `RESERVE.response_payload` đã settle | không phát sinh balance movement mới |

Migration liên quan:

- [`V2026120401__ai_credit_metering.sql`](../../../src/main/resources/db/migration/V2026120401__ai_credit_metering.sql)
- [`V2026120402__ai_credit_consistency_columns.sql`](../../../src/main/resources/db/migration/V2026120402__ai_credit_consistency_columns.sql)
- [`V2026120403__ai_credit_period_consistency.sql`](../../../src/main/resources/db/migration/V2026120403__ai_credit_period_consistency.sql)

## 13. Ranh giới hiện tại

Các call site đã migrate phải đi qua template chung. Khi thêm feature AI mới cần search toàn bộ `OpenAiClient` call site.

Hiện tại một số thao tác cũ trong `AIQuestionServiceImpl`, như sinh set câu hỏi và đánh giá tiến độ program, vẫn gọi trực tiếp `OpenAiClient`. Các flow này cần migrate trước khi kết luận yêu cầu “tất cả AI call site” đã hoàn tất.

## 14. Kiểm thử liên quan

```powershell
.\scripts\testcheck\run-credit-tests.ps1
```

Kết quả targeted test gần nhất: `53 tests successful, 0 failed`.

