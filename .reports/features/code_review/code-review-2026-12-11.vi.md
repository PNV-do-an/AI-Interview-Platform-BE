# Báo cáo review codebase AI Interview Platform Backend

Ngày review: 11/12/2026. Skill: `code-review-and-quality`.

## Kết luận

**Request changes.** Có lỗi cần xử lý trong chuyển đổi AI credit, vòng đời thanh toán và việc tính phí kết quả AI không hợp lệ. Ưu tiên sửa các mục P1 trước khi phát hành.

Đây là review hiện trạng, không phải review diff/PR. Tất cả phát hiện dưới đây là vấn đề đã có tại snapshot được đọc; không kết luận chúng là regression của commit cuối.

## Phạm vi và bằng chứng

- Ref: branch `dev`, commit `6dcc6da2713ef0907c160681822b033c09716a68`.
- Inventory: 526 file Java production, 80 file trong `../../../src/test/java`. Không khẳng định đã đọc từng dòng của toàn bộ 526 file.
- Rà soát ưu tiên security filter, auth/session/2FA/reset password, controller guards, ví/rút tiền/payOS/order, AI execution/ledger/migration, và một phần document services. Đọc test ví và order cùng các điểm gọi liên quan.
- Trước review, tracked working tree không có diff; có sẵn `../../../.agents`, `.codex/`, `skills-lock.json` và hai tài liệu request-flow chưa tracked. Giữ nguyên các file này.
- Java 17.0.14 có sẵn. Không tìm thấy `mvn` trên PATH; `mvnw.cmd` tham chiếu `.mvn/lib/*` nhưng thư mục `.mvn` không tồn tại.
- Chạy `./mvnw.cmd -o test` dừng trước compilation: `ClassNotFoundException: org.apache.maven.wrapper.MavenWrapperMain`. **Chưa xác nhận build hoặc tests pass.**
- Không chạy mutation test: chưa có test runner hoạt động; không sửa production source để tạo bằng chứng giả. Các kịch bản dưới đây là phân tích tĩnh, chưa tái hiện bằng database/concurrency test.
- Không kiểm tra CVE trực tuyến, không chạy dependency vulnerability scanner; không đưa ra kết luận dependencies an toàn.

Mức độ: P1 = Required, ưu tiên cao; P2 = Required, ưu tiên kế tiếp. Optional là cải thiện không chặn phát hành. Mỗi phát hiện có điều kiện kích hoạt, ảnh hưởng, hướng sửa và test cần bổ sung.

## Các phát hiện cần xử lý

### 1. [P1 — Required] Spring bỏ qua dependency chuyển đổi credit cũ

**Vị trí:** `src/main/java/com/aiinterview/platform/service/ai/credit/CreditLedgerService.java:64` (constructor; thêm các nhánh tại dòng 198 và 236).

Constructor có `@Autowired` chỉ nhận bốn tham số rồi gọi constructor năm tham số với `null`. Vì vậy bean Spring luôn có `legacyMigrationService == null`, mặc dù migration service tồn tại. Các nhánh migration trong `ensurePeriod` và `reserve` không thực thi.

**Kích hoạt/ảnh hưởng:** user còn credit legacy gọi endpoint AI tính phí trực tiếp trước khi gọi API đọc balance. `AiExecutionTemplate` gọi `ensurePeriod`, nhưng số dư cũ không được nhập: user có thể bị từ chối vì thiếu credit hoặc chỉ được sử dụng grant mới. `AiCreditServiceImpl.getBalance*` có gọi migration nên việc frontend đọc balance trước có thể che lỗi; đó không phải guard đảm bảo cho endpoint AI.

**Sửa:** dùng một constructor production nhận đủ dependency bắt buộc; bỏ fallback `null`. Tách fixture test khỏi cách wiring bean thực tế.

**Test:** Spring context test kiểm tra legacy ledger được chuyển đúng một lần khi user gọi AI trực tiếp, không gọi API balance trước; kiểm tra tổng ledger bằng balance.

### 2. [P1 — Required] Approve và reject withdrawal có thể cùng thành công

**Vị trí:** `src/main/java/com/aiinterview/platform/service/payment/impl/WithdrawalServiceImpl.java:63` và `:74`.

Cả hai method đọc `findById`, kiểm tra `PENDING`, rồi ghi trạng thái. `WithdrawalRepository` không có locking read; entity `Withdrawal` không có `@Version`. Transaction đơn thuần không ngăn hai transaction cùng đọc `PENDING`.

**Kịch bản:** admin A approve đồng thời admin B reject. B hoàn tiền vào ví; A vẫn có thể ghi `PAID`, hoặc B ghi đè thành `REJECTED` sau khi A đã nhận kết quả approve. Hệ thống có thể vừa xác nhận yêu cầu đã thanh toán vừa hoàn tiền. Chưa có bằng chứng ứng dụng tự chuyển khoản ngân hàng; rủi ro chắc chắn là trạng thái và số dư không nhất quán.

Unique idempotency key `WD-REV-{id}` bảo vệ hoàn tiền trùng giữa hai reject, nhưng không giải quyết approve đối đầu reject.

**Sửa:** khóa withdrawal trước kiểm tra trạng thái bằng `PESSIMISTIC_WRITE`, hoặc chuyển trạng thái bằng conditional update `WHERE status = PENDING` rồi kiểm tra affected-row count. Giữ hoàn tiền trong cùng transaction thắng chuyển trạng thái.

**Test:** hai transaction đồng bộ điểm đọc PENDING; chạy approve/reject đồng thời, chỉ một được thành công và balance phải khớp trạng thái cuối.

### 3. [P1 — Required] Đơn đã hủy vẫn có thể nhận tiền nhưng không được xử lý hoàn tất

**Vị trí:** `src/main/java/com/aiinterview/platform/service/commerce/impl/OrderServiceImpl.java:65` và `:91`.

`createForOrder` tạo payment link khi order PENDING. Sau đó `cancel` chỉ đổi trạng thái order, không vô hiệu hóa link. Nếu khách tiếp tục thanh toán link còn hoạt động, `markPaidFromGateway` từ chối order CANCELLED bằng exception.

`PayosServiceImpl.confirmSuccess` gọi method này trong transaction: exception làm rollback xác nhận ở BE dù phía provider đã nhận tiền. Retry cùng logic không giải quyết được order đã hủy. Đây là lỗi vòng đời ngay cả khi không có request đồng thời.

**Sửa:** định nghĩa policy khi hủy có payment link: hủy/đối soát provider trước khi chốt, hoặc ghi nhận late payment và đưa vào luồng hoàn tiền/xử lý thủ công có trạng thái rõ ràng. Không bỏ payment đã được provider xác nhận.

**Test:** tạo link → cancel order → provider PAID → webhook; phải ghi nhận tiền đã nhận và có kết quả nghiệp vụ/hoàn tiền xác định, retry idempotent.

### 4. [P1 — Required] Cancel và xác nhận thanh toán order có thể ghi đè nhau

**Vị trí:** `src/main/java/com/aiinterview/platform/service/commerce/impl/OrderServiceImpl.java:60` và `:92`.

Hai luồng đọc order bằng truy vấn không khóa rồi quyết định dựa trên PENDING. Entity không có optimistic version; repository không có locking read. Khóa payOS transaction không khóa order mà endpoint cancel đang sửa.

**Kịch bản:** cancel và webhook cùng đọc PENDING. Webhook lưu PAID và gửi email, sau đó cancel lưu CANCELLED. Provider transaction có thể SUCCESS trong khi order cuối là CANCELLED. Đây là race riêng với late payment tuần tự ở mục 3.

**Sửa:** gom policy chuyển trạng thái order vào một service; cả cancel và gateway callback phải lấy cùng row lock hoặc dùng conditional update. Xử lý side effect email sau commit.

**Test:** concurrency test cancel/paid trên MySQL với hai transaction; đối chiếu order, payOS transaction và email sau commit.

### 5. [P1 — Required] Validate schema AI sau khi đã settle credit

**Vị trí:** `src/main/java/com/aiinterview/platform/service/ai/FreeInterviewAssistantService.java:45`, `:81`, `:104`.

Handler truyền vào `AiExecutionTemplate` chỉ parse JSON bằng `readTree`. Các kiểm tra `questionText` không rỗng và điểm rubric trong 0..100 nằm sau khi `execute` trả về. Trong template, settle credit diễn ra trước khi trả kết quả.

**Kích hoạt/ảnh hưởng:** provider trả JSON hợp lệ cú pháp như `{}`. Template coi handler thành công và settle trong chế độ tính phí; service sau đó ném `AIServiceException`. User nhận lỗi nhưng vẫn bị trừ credit, và retry/validation của template không xử lý được lỗi schema này. Ở chế độ miễn phí không có ảnh hưởng trừ credit.

**Sửa:** đưa parse và toàn bộ validation nghiệp vụ vào `AiFeatureHandler.parseResponse`/callback tương ứng, trả DTO đã hợp lệ từ template. Có thể dùng success finalizer hiện có nếu phù hợp; không để validation cần refund nằm ngoài execution lifecycle.

**Test:** mock provider trả `{}`, câu hỏi rỗng, rubric thiếu trường/điểm ngoài miền; assert không settle thành công, retry/refund theo policy, endpoint trả lỗi phù hợp.

### 6. [P2 — Required] CORS bỏ qua danh sách origin cấu hình

**Vị trí:** `src/main/java/com/aiinterview/platform/security/jwt/JwtSecurityConfig.java:89`.

Bean inject `cors.allowed-origins` nhưng luôn dùng `setAllowedOriginPatterns(List.of("*"))` và `allowCredentials(true)`. Cấu hình allowlist của deployment không có tác dụng; mọi origin được chấp nhận theo CORS.

**Ảnh hưởng đã xác nhận:** mất ranh giới origin dự định trong cấu hình. Auth đang dùng Bearer header nên riêng cấu hình này chưa đủ để chứng minh lấy cắp token hoặc takeover tài khoản; không coi CORS là cơ chế thay thế authorization.

**Sửa:** parse allowlist từ property, validate cấu hình khi khởi động, chỉ bật credentials khi flow thực tế cần.

**Test:** origin được phép nhận header CORS; origin ngoài danh sách không nhận allow-origin; kiểm tra cả preflight.

### 7. [P2 — Required] Endpoint danh sách order đọc và sort toàn bộ dữ liệu trong RAM

**Vị trí:** `src/main/java/com/aiinterview/platform/service/commerce/impl/OrderServiceImpl.java:120`.

`getAllOrders` gọi `findAll()`, sort stream rồi tạo toàn bộ DTO. `OrderController` expose qua GET `/api/v1/orders/admin/all` cho ADMIN/STAFF, không nhận paging. Khi có N order, mỗi request giữ O(N) entity/DTO và sort O(N log N); response không có giới hạn. Chưa benchmark nên không gán con số latency hay RAM cụ thể.

**Sửa:** dùng `Pageable` có max page size, sort trong SQL với thứ tự ổn định (`createdAt`, `id`), projection nếu DTO chỉ cần một phần dữ liệu. Áp dụng paging cho lịch sử cá nhân và withdrawal lists khi xử lý cùng nhóm API.

**Test:** dữ liệu lớn hơn một trang; xác nhận giới hạn kích thước, thứ tự và không bỏ/trùng record giữa trang theo contract.

## Đánh giá năm trục

| Trục | Kết quả |
|---|---|
| Correctness | Cần sửa wiring migration, trạng thái giao dịch và thời điểm validate AI. |
| Readability & simplicity | Optional: các file `AdminUserServiceImpl` (892 dòng), `PayosServiceImpl` (871), `TopCvImportServiceImpl` (795) là ứng viên tách theo trách nhiệm khi sửa tiếp; kích thước riêng không phải blocker. |
| Architecture | Nên có một policy chuyển trạng thái order/withdrawal; dependency migration phải bắt buộc; DTO AI hợp lệ phải là đầu ra của execution lifecycle. |
| Security | Có method guards cho các endpoint nhạy cảm đã đọc; JWT filter kiểm tra session sống, token version và purpose 2FA. CORS cần sửa. Không kết luận toàn bộ endpoints an toàn. |
| Performance | Danh sách order không giới hạn. Điểm tốt: template AI có reserve/settle qua service và tách lời gọi provider khỏi transaction ledger ngắn. |

**Optional — tài liệu:** README gốc mô tả Python AI service, LiveTalking và đường dẫn repo AI trong khi project hiện tại là Spring Boot Maven. Thay bằng hướng dẫn chạy BE, biến môi trường mẫu không chứa secret, migration và test prerequisites; link sang tài liệu AI riêng. Đây là lệch nội dung thật, không phải lỗi encoding hiển thị terminal.

## Kế hoạch xử lý và verification tiếp theo

1. Sửa constructor migration và bổ sung Spring wiring test.
2. Sửa state transitions withdrawal/order; thêm integration test đồng thời trên MySQL và test late payment.
3. Đưa validation AI vào handler; kiểm tra settle/refund bằng mock provider.
4. Sửa CORS và pagination thành các thay đổi nhỏ, có contract test riêng.
5. Khôi phục Maven wrapper hoạt động hoặc cung cấp Maven được quản lý. Chạy build và suite trước/sau các sửa đổi; sau đó mutation test một guard trạng thái và xác nhận test thất bại khi guard bị đảo.

Không sửa source nghiệp vụ, không xóa dead code, không nâng dependency trong lần review này. Các finding chưa được giải quyết; báo cáo là đầu ra để lập kế hoạch sửa và kiểm chứng tiếp.
