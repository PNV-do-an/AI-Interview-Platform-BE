# Báo cáo tối ưu tải dashboard — 2026-12-18

## Kết quả trên nhánh `feature/optimize-dashboard-loading`

- Ứng viên: năm nguồn (đơn, hồ sơ, CV, phiên luyện, việc làm) có loading/error/retry riêng; không hiển thị số 0 như dữ liệu đã xác nhận khi request chưa xong. Không cache dữ liệu riêng tư; refetch khi mở lại trang.
- FE: lazy-load các màn và layout theo route, Suspense fallback; khử GET `/admin/dashboard?days=30` đang chờ đồng thời giữa admin shell và dashboard theo token/khoảng ngày. Không cache response sau khi request xong. `usePublicSettings` đã có cơ chế khử trùng, không sửa.
- BE: `/mock-interviews/my` lấy số câu trả lời trong một truy vấn nhóm cho trang phiên hiện tại, thay vì tải danh sách câu trả lời cho từng phiên. Phiên chưa trả lời vẫn có `answeredCount=0`, giữ phân trang/thứ tự.

## Kiểm tra

- FE `npx tsc --noEmit`: đạt. `npm test -- --watch=false --runInBand --silent`: 11 suites, 53 tests đạt (lần chạy không `--silent` có các cảnh báo React/Jest sẵn có). Test bổ sung xác nhận admin single-flight chỉ chia sẻ cùng phiên/khoảng ngày khi đang chờ và không tái dùng response giữa hai phiên.
- FE `npm run build`: đạt, còn ESLint warnings cũ. Baseline `main` gzip ~566,21 KB; sau đổi `main` ~84,97 KB gzip, thêm shared chunk ~180,69 KB và chunk theo route. Đây là **kích thước file**, không phải thời gian tải trang hay tổng byte tải ở `/login`.
- BE `mvn -Dtest=MockInterviewServiceImplTest test` qua Docker `maven:3.9-eclipse-temurin-21`: 11 tests, 0 lỗi. Maven wrapper tại máy thiếu JAR; máy không cài Maven CLI.
- `git diff --check`: không có lỗi whitespace (chỉ thông báo chuyển LF/CRLF).
- Rebuild local: `.\dev.ps1 restart -Build` hoàn tất, Docker Compose dựng lại FE/BE và MySQL (giữ volume). Backend biên dịch và khởi động thành công; `GET http://localhost:8080/api/v1/packages` trả 200. Chưa gọi endpoint cần tài khoản đăng nhập để smoke dữ liệu riêng tư.

## Review trước khi gộp

- Không thấy lỗi Critical/High trong phạm vi diff: API, phân trang và quyền không đổi; request admin chỉ chia sẻ khi đang chờ cùng token/range, không lưu private response dài hạn.
- BE unit test chứng minh số đếm phiên có câu trả lời/không có câu trả lời và chỉ một lời gọi truy vấn nhóm; ứng dụng khởi động được với DB local (Spring Data xác nhận JPQL khi tạo repository). Chưa benchmark/query-count endpoint đã xác thực với cùng dataset.
- FE giữ design system hiện có, chỉ thay trạng thái loading/error/retry, không thêm số liệu giả. Trang admin vẫn chờ `Promise.all` — ngoài phạm vi tối ưu đợt này.

## Giới hạn / cần nghiệm thu

- Chưa deploy; chưa so sánh network/timing của cùng tài khoản ở staging sau khi thay đổi, chưa thử cold start Render hay xác nhận query count qua Hibernate/DB thực. Không có cam kết giảm số giây cố định.
- Admin dashboard vẫn dùng `Promise.all` và loading gộp; đợt này chỉ khử GET trùng đang chạy. Workspace orders vẫn là đường tải cũ.
- Không thêm keepalive, dịch vụ trả phí, dữ liệu giả hoặc cache private dùng chung.
- Người dùng đã yêu cầu gộp nhánh; sau khi review, commit/push và tạo PR vào `dev` ở cả hai repo. Không tự triển khai production.
