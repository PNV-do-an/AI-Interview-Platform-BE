# Acceptance Criteria — Hoàn thiện `/account`

- Loại: feature; phạm vi: full-stack; nhánh: `feature/complete-account-page`; chốt: 2026-12-18.
- Bản đồ UI/contract và các non-goal: `AI-Interview-Platform-FE/spec/features/complete-account-page.md`.

## AC1 — Hồ sơ và avatar
Given ứng viên đăng nhập, when mở `/account`, then email/SĐT/avatar/trạng thái email/mật khẩu lấy từ `GET /api/user/profile`, không dùng dữ liệu minh họa. When tải/xóa ảnh hợp lệ, then ảnh thay đổi qua API và còn đúng sau reload; file sai định dạng hoặc >2MB bị chặn.

## AC2 — Điểm an toàn
Given hồ sơ và 2FA đã tải, when tính điểm, then cộng chính xác email xác minh 30 + có SĐT 20 + 2FA 50; `>=80` Tốt, `50–79` Khá, `<50` Cần cải thiện. Khi dữ liệu đang tải/lỗi không thay bằng số bịa. Gợi ý thay đổi theo trạng thái thật.

## AC3 — Bảo mật và phiên đã có
Given ứng viên có phiên hợp lệ, when bật/tắt 2FA, then QR/OTP/mã dự phòng và nhãn cập nhật theo API hiện có. When thu hồi phiên, then kết quả phiên tải lại phản ánh server. Mật khẩu dùng luồng đặt lại qua email hiện có.

## AC4 — Thông báo
Given trang tải, then email nhận thông báo là email tài khoản và permission là trạng thái browser. Given 3 toggle được sửa, when bấm Lưu, then `PUT /api/user/notification-preferences` ghi đủ ba giá trị và GET/reload trả đúng; payload thiếu field trả 400. Không khẳng định đã gửi email/push.

## AC5 — Liên kết Google/GitHub
Given ứng viên đăng nhập, when liên kết qua Google credential hoặc GitHub code+state+redirect URI, then tài khoản provider mới được ghi với provider user id/email; provider id thuộc user khác trả 409, credential sai trả 400 tại modal không đăng xuất. When hủy liên kết, then phương thức OAuth đó bị chặn đăng nhập cho tới khi kết nối lại; không được hủy provider cuối cùng nếu chưa đặt mật khẩu. LinkedIn không thuộc phạm vi.

## AC6 — Tạm khóa
Given ứng viên nhập đúng mật khẩu, when xác nhận tạm khóa, then `deactivatedAt` được ghi, `tokenVersion` tăng, mọi phiên bị thu hồi và UI về `/login` có notice. Given mật khẩu sai, then 400 giữ nguyên phiên. Given lần đăng nhập hợp lệ kế tiếp, then tự xóa mốc tạm khóa.

## AC7 — Yêu cầu xóa
Given ứng viên nhập đúng mật khẩu và đúng `XOA`, when xác nhận, then `deletedAt` được ghi, phiên bị thu hồi, token cũ bị từ chối, không thể đăng nhập lại, UI về `/login` với notice rằng admin có thể khôi phục. Mật khẩu sai/`XOA` sai trả 400 và không đánh dấu xóa. Không mô tả xóa vật lý vĩnh viễn.

## AC8 — Auth và tương thích
Given token bị thu hồi, when gọi profile/account API, then trả 401 thay vì NPE 500. Given user OAuth mới, then `passwordSet=false`; đặt/đổi mật khẩu thành công set `true`. Auto-link theo email đã xác minh không tạo duplicate `(user_id,provider)`. GitHub chỉ dùng email có `verified=true` từ `/user/emails`. Migration chạy được với MySQL native ENUM và Hibernate validation.

## AC9 — Chất lượng và bàn giao
Given thay đổi ở BE/FE, then typecheck, unit tests, build và API/browser smoke đạt; Docker `.\dev.ps1 restart -Build` hoàn tất; report nêu giới hạn OAuth live và Testcontainers. Không commit/push/merge trước khi người dùng yêu cầu.
