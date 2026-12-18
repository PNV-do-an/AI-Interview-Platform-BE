# Năng lực cốt lõi AI từ rubric phỏng vấn

- Type: feature
- Scope: Full-stack
- Repo: both
- Branch: `feature/ai-competency-scores`
- Slug: `ai-competency-scores`
- Date: 2026-12-18
- Status: Partial

## 1. Requirement
Thay các điểm demo tại khối “Năng lực cốt lõi AI” trên dashboard ứng viên bằng điểm năng lực lấy từ kết quả phỏng vấn đã chấm.

## 2. Acceptance Criteria
| # | Acceptance Criterion | Status | Notes |
|---|---|---|---|
| 1 | API trả trung bình rubric đã lưu cho bốn chiều, làm tròn số nguyên | Done | Tổng hợp độc lập từng chiều từ báo cáo của phiên đã hoàn tất |
| 2 | Chỉ tính báo cáo thuộc ứng viên đang đăng nhập | Done | Endpoint ROLE_USER lấy principal hiện tại; truy vấn lọc theo candidate ID |
| 3 | Chiều chưa có điểm hiển thị “Chưa có dữ liệu”, không gán số mẫu | Done | Null được giữ nguyên; không vẽ thanh khi không có điểm |
| 4 | Không có rubric hiển thị trạng thái rỗng trung thực | Done | Card hướng dẫn hoàn thành phiên phỏng vấn AI |
| 5 | Lỗi/tải dữ liệu độc lập và có retry | Done | Dùng `useDashboardResource`, không chặn các khối dashboard khác |
| 6 | Nhãn khớp với các field rubric thật | Done | Chuyên môn, kinh nghiệm dự án, tư duy, truyền đạt |

## 3. Design (FE scope)
- UX/UI: not needed — cập nhật dữ liệu và trạng thái trong card dashboard hiện có, không thêm màn hay luồng mới.
- Visual design: not needed.
- Key decisions: Giữ cấu trúc thanh điểm; chỉ đổi nội dung sang tên rubric hiện có. Bỏ nhãn demo và không hiển thị phần trăm giả.

## 4. Implementation Summary
- BE thêm `GET /api/v1/mock-interviews/my/competencies` có guard `ROLE_USER`, trả trung bình bốn chiều rubric từ các báo cáo của chính ứng viên. Mỗi chiều được tính độc lập; giá trị không có dữ liệu trả `null`. Không thay đổi schema.
- FE dashboard gọi endpoint riêng; hiển thị bốn điểm thật, empty/loading/error/retry states. Chú thích và nhãn “Khối demo” của card được gỡ.
- Đã cập nhật spec FE và acceptance criteria.

## 5. File Changes
| Status | File | Description |
|--------|------|-------------|
| Added | `src/main/java/com/aiinterview/platform/model/dto/response/InterviewCompetencyScoresResponse.java` (BE) | DTO bốn điểm nullable và làm tròn trung bình |
| Modified | `src/main/java/com/aiinterview/platform/model/repository/InterviewReportRepository.java` (BE) | Aggregate query lọc candidate và phiên hoàn tất |
| Modified | `src/main/java/com/aiinterview/platform/service/interview/MockInterviewService.java` (BE) | Thêm service contract |
| Modified | `src/main/java/com/aiinterview/platform/service/interview/impl/MockInterviewServiceImpl.java` (BE) | Triển khai tổng hợp điểm |
| Modified | `src/main/java/com/aiinterview/platform/controller/interview/MockInterviewController.java` (BE) | Endpoint candidate-only |
| Modified | `src/test/java/com/aiinterview/platform/controller/AvatarInterviewApiIntegrationTest.java` (BE) | Kiểm tra trung bình, ownership và trạng thái chưa có dữ liệu |
| Added | `.reports/features/ai-competency-scores/acceptance-criteria.md` (BE) | Acceptance criteria |
| Modified | `src/models/Interview.model.ts` (FE) | Kiểu response |
| Modified | `src/services/interview.service.ts` (FE) | Client gọi API |
| Modified | `src/views/pages/DashboardPage.tsx` (FE) | Nối dữ liệu và trạng thái card |
| Modified | `spec/INDEX.md` (FE) | Cập nhật trạng thái màn dashboard |
| Modified | `spec/features/dashboard-account-completion.md` (FE) | Gỡ ghi chú API cũ |
| Added | `spec/features/ai-competency-scores.md` (FE) | Hợp đồng và hành vi UI |

## 6. Review Results
- Verdict: Approve (sau khi sửa finding)
- Findings by severity:
  - High — `AvatarInterviewApiIntegrationTest.java`: fixture của ứng viên khác có điểm 0 nhưng test lại mong null. Đã sửa để kỳ vọng 0, đồng thời bổ sung ứng viên chưa có báo cáo để kiểm tra null.
  - High — `InterviewCompetencyScoresResponse.java`: runtime aggregate tuple shape caused an array bounds error. Replaced with typed JPQL constructor projection; review found no remaining projection/null/rounding issue.
  - Critical/High unresolved: none.

## 7. Testing Results
### Unit/Build Tests
- Command: `npx tsc --noEmit` (FE)
- Result: Passed.
- Command: `npm run build` (FE)
- Result: Passed; còn các ESLint warnings đã tồn tại ở file khác, không phát sinh từ thay đổi này.
- Command: `docker exec -w /app aiinterview-backend-dev mvn -DskipTests test-compile`
- Result: Passed on the final DTO; `docker exec -w /app aiinterview-backend-dev mvn -DskipTests compile` also passed after the typed-projection adjustment.

### API Tests
| Endpoint | Method | Expected | Actual | Result |
|----------|--------|----------|--------|--------|
| `/api/v1/mock-interviews/my/competencies` | GET | Candidate-only endpoint; aggregate assertions cover ownership and nulls | Unauthenticated smoke request returned HTTP 401; authenticated integration assertions chưa chạy | Partial |

Ghi chú: `mvn -Dtest=AvatarInterviewApiIntegrationTest test` không chạy được vì Testcontainers bên trong container không truy cập Docker daemon (`/var/run/docker.sock` không được mount). Sau sửa lỗi, ứng dụng BE đã khởi động trong Docker, JPA repository query khởi tạo thành công và request chưa xác thực được chặn bằng HTTP 401.

### Docker Rebuild
- Command: `.\dev.ps1 restart -Build`
- Result: Passed; frontend/backend images build và stack khởi động sau sửa lỗi. Backend Spring Boot started.

## 8. Open Issues / Follow-ups
- Chạy lại `AvatarInterviewApiIntegrationTest` trong môi trường có Docker socket/Testcontainers truy cập được để xác nhận các assertion API end-to-end. Đây là lý do trạng thái tổng thể là Partial.
