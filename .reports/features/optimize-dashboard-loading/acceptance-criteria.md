# Acceptance Criteria — Tối ưu cảm nhận tải dashboard (BE)

- Nhánh `feature/optimize-dashboard-loading`; 2026-12-18. Đối chiếu FE spec: `AI-Interview-Platform-FE/spec/features/optimize-dashboard-loading.md`.
- Mục tiêu: giữ contract và phân quyền hiện hành; chỉ cải thiện BE nếu đo/profile cho thấy nút thắt truy vấn hoặc request lặp có thể xử lý miễn phí, không biến mọi dữ liệu động thành cache lâu hạn.

## Baseline và cách đánh giá

Quan sát **được cung cấp trong yêu cầu**, chưa tái đo tại thời điểm viết: Vercel HTML ~0,31s, public BE GET warm ~0,34s, batch API dashboard đồng thời ~3–4s; Render Free idle ~15 phút có thể cold start ~1 phút. Các số khác điều kiện (HTML vs API, warm vs cold, batch vs từng GET) không cộng/trừ hoặc dùng làm bảo đảm SLA. Đo sau thay đổi với cùng user, dữ liệu và trạng thái warm; log từng endpoint/query, số request, thời gian/SQL nếu có; báo cold start riêng và không coi FE/SQL optimization là cách tránh cold start.

## Phạm vi / non-goals

- Trong phạm vi: các GET đang phục vụ `/dashboard` ứng viên (`/api/v1/applications/my`, `/api/v1/candidate-profile`, `/api/v1/cv`, `/api/v1/mock-interviews/my`, `/api/v1/jobs`), `/api/v1/orders/my` cho workspace, `/api/v1/settings/public`, và admin (`/api/v1/admin/dashboard?days=7|30|90`, audit-logs, moderation queue/detail); kiểm tra truy vấn nặng nếu có số đo và giữ nguyên JSON `ApiResponse`, phân trang/filter/roles. Chỉ thêm tối ưu query/index sau khi xác nhận với kế hoạch truy vấn, test dữ liệu thật và không gây regression.
- Không yêu cầu endpoint dashboard mới, aggregate số theo trạng thái từ trang đầu, đổi trả về dữ liệu giả, cache private chung giữa users, precompute gây stale không có invalidation, cron ping/keepalive Render, hay trả phí nâng cấp hạ tầng. Việc FE single-flight, render theo từng nguồn, split route là FE; BE không cam kết đưa cold start về mức warm.

## Given / When / Then

### AC1 — Hợp đồng và quyền không đổi
Given ứng viên/nhà tuyển dụng/ADMIN/STAFF hoặc guest gọi các endpoint trong phạm vi, When truy vấn với quyền hợp lệ/không hợp lệ, Then status, quy tắc 401/403, cấu trúc `ApiResponse.data`, thứ tự/phân trang và phạm vi theo user như trước; `/api/v1/admin/dashboard` chỉ ADMIN và `days` chỉ 7, 30, 90 (giá trị khác trả 400). Không trả dữ liệu cá nhân của user khác dù request trùng query.

### AC2 — Dashboard ứng viên đúng dữ liệu
Given hồ sơ có đơn ứng tuyển, CV và phiên luyện, When gọi các GET `/applications/my?page=0&size=10`, `/candidate-profile`, `/cv`, `/mock-interviews/my?page=0&size=10`, `/jobs?page=0&size=5`, Then dữ liệu thật và `totalElements`/thứ tự hiện có được giữ; không diễn giải số dòng trang đầu thành thống kê toàn bộ các trạng thái. Given một nguồn lỗi hoặc timeout, When nguồn khác hoàn tất, Then BE không bắt buộc các API độc lập đợi batch chung hoặc trả dữ liệu giả.

### AC3 — Dashboard admin và thay đổi trạng thái
Given ADMIN gọi `GET /api/v1/admin/dashboard?days=30`, When xử lý, Then số user/job/interview/moderation và 12 bucket tháng theo contract hiện có là số thật, `days` áp dụng đúng các chỉ số theo kỳ; `audit-logs` và moderation queue/detail giữ contract riêng. Given job được duyệt, đơn/phiên mới phát sinh hoặc admin đổi `days`, When đọc lại, Then kết quả phản ánh dữ liệu mới theo chính sách cache hữu hạn/invalidation nếu cache được áp dụng, không bị badge/metrics cũ che giấu.

### AC4 — Cache an toàn nếu triển khai
Given cache/public HTTP policy được thêm, When đọc `/settings/public` rồi admin cập nhật settings, Then lần đọc tiếp theo sau invalidation/TTL nhận cấu hình mới; endpoint công khai chỉ chứa dữ liệu được phép chia sẻ. Given authenticated response (CV, đơn, session, orders, admin dashboard/audit/moderation), When hai user/role/token khác nhau đọc cùng URL, Then không có shared-cache leak; nếu cache private dùng ở BE thì khóa theo quyền/user/query, TTL hữu hạn và invalidation sau mutation tương ứng. 401/403/5xx không được lưu như response thành công.

### AC5 — Có bằng chứng trước khi tối ưu SQL
Given batch dashboard warm vẫn chậm, When profile từng request và truy vấn liên quan (nhất là `AdminDashboardServiceImpl.getDashboard` với nhiều phép đếm và `monthlyTrends`, moderation detail), Then xác định chi phí đo được, chọn thay đổi nhỏ có giải thích; nếu không có bằng chứng nút thắt BE thì ghi “không cần sửa BE” thay vì tạo cache/index/endpoint tùy tiện. Given có chỉnh query/index, When so với trước trên cùng dataset/điều kiện, Then kiểm chứng kết quả trả về bằng nhau, access control không đổi, không có lỗi migration và ghi thời gian/query count trước–sau không hứa hẹn mức tăng cố định.

### AC6 — Nghiệm thu và giới hạn vận hành
Given staging/prod Render Free đang warm hoặc vừa thức dậy sau idle, When thử truy cập dashboard, Then ghi riêng độ trễ cold start so với request warm, timeout/5xx và tải các endpoint; FE vẫn có loading/retry hợp lệ, không thêm request ping định kỳ hay hack giữ server thức. Given thay đổi BE, When chạy test liên quan + build/smoke theo điều kiện khả dụng, Then báo kết quả và giới hạn môi trường, không tuyên bố đạt SLA khi chưa đo.
