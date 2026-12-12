# Bug 2 và 3: withdrawal concurrency và hủy thanh toán order

- Branch: `fix/bug-code-review-11-12-2026`
- Phạm vi được duyệt: giữ kiểm tra status PENDING; khóa withdrawal; hủy/đối soát payOS trước khi chốt hủy order. Không thêm bảng blacklist, trạng thái late payment hoặc chức năng hoàn tiền mới.
- Working copy có thay đổi của người dùng tại Withdrawal entity/repository/service và CreditLedgerService trước implementation; giữ nguyên các chỉnh sửa không thuộc phạm vi.

## Acceptance criteria

1. Given withdrawal PENDING, when approve/reject chạy, then đọc bằng pessimistic write lock trong transaction trước khi kiểm tra status.
2. Given withdrawal không còn PENDING, when approve/reject tiếp theo chạy, then từ chối, không hoàn tiền thêm.
3. Given order PENDING có các payment link, when hủy, then hủy và xác minh từng link ở payOS trước khi ghi CANCELLED.
4. Given provider đã PAID, when hủy, then ghi nhận PAID và trả lỗi từ chối hủy; không rollback việc ghi nhận PAID vì lỗi từ chối đó.
5. Given timeout, chữ ký sai, trạng thái chưa rõ hoặc thanh toán một phần, when hủy, then không ghi CANCELLED.
6. Given order chưa có payment transaction, when chủ đơn hủy, then cho phép hủy như trước.
7. Given yêu cầu tạo link hoặc xác nhận thanh toán cạnh tranh với hủy, then dùng cùng khóa order để tuần tự hóa việc xử lý.

## Verification cần thực hiện

- Unit tests withdrawal status/refund; order cancellation policy; HTTP mock payOS cancel/query và chữ ký.
- Integration test nhiều transaction trên MySQL vẫn cần xác nhận khóa và transaction commit/rollback thực tế; mock test không thay thế bằng chứng này.
- Khôi phục/sử dụng Maven có sẵn nếu Maven wrapper không chạy; không kết luận Completed khi chưa chạy được test.
