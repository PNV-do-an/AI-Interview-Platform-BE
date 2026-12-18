# Hoàn thiện trang Cài đặt tài khoản ứng viên

- Type: feature
- Scope: Full-stack (BE + FE)
- Repo: `AI-Interview-Platform-BE`, `AI-Interview-Platform-FE`
- Branch: `feature/complete-account-page` ở cả hai repo
- Slug: `complete-account-page`
- Date: 2026-12-18
- Status: Partial — OAuth Google/GitHub thật cần cấu hình origin/redirect trên provider để kiểm tra end-to-end; các luồng nội bộ đã qua API/browser.

## 1. Requirement

Hoàn thành mọi tính năng trong `/account`, thay các khối demo bằng hành vi thật. Chi tiết BA/contract/UX: [spec FE](../../../../AI-Interview-Platform-FE/spec/features/complete-account-page.md) (đường dẫn từ workspace), [acceptance criteria](acceptance-criteria.md).

## 2. Acceptance Criteria

| # | Acceptance Criterion | Status | Notes |
|---|---|---|---|
| AC1 | Hồ sơ và avatar lấy từ API, giữ sau reload | Done | Browser upload/reload/xóa ảnh probe PNG |
| AC2 | Điểm an toàn + gợi ý động | Done | Browser: email+SĐT, chưa 2FA = 50/100 “Khá”; unit test các ngưỡng |
| AC3 | 2FA, phiên, mật khẩu đã có | Done | QR/modal browser; các endpoint giữ nguyên luồng |
| AC4 | Email/permission + lưu ba toggle | Done | Browser đổi `true/false/true` → `false/true/false`, lưu và reload đúng |
| AC5 | OAuth Google/GitHub link/unlink | Partial | API trả 400/409 và guard; browser modal, unlink; provider OAuth live chưa verify vì cần origin/redirect |
| AC6 | Tạm khóa + thu hồi + tự mở | Done | API E2E + browser notice `/login`, đăng nhập lại mở khóa |
| AC7 | Yêu cầu xóa mềm + thu hồi | Done | API E2E mật khẩu/XOA sai, thành công, token cũ và login bị chặn |
| AC8 | Auth/migration/verified email | Done | V29, auth guard; test GitHub public email không xác minh |
| AC9 | Chất lượng + Docker | Done | Typecheck/tests/build, API/browser, `restart -Build`; giới hạn ghi bên dưới |

## 3. Design (FE scope)

- UX/UI: `AI-Interview-Platform-FE/.reports/features/complete-account-page/ux-ui.md`; giữ card + modal hiện có, bổ sung loading/error/empty/dirty trạng thái từng khối.
- Visual design: `AI-Interview-Platform-FE/.reports/features/complete-account-page/design.md`; tiếp tục token `candidateKit`/`adminKit`, không dựng màn mới/thiết kế lại shell.
- Ảnh kiểm tra trên local (probe user, trước thay avatar): [account-page-local.png](account-page-local.png).

## 4. Implementation Summary

- BE: migration V29, entity/repo/DTO cho OAuth links và notification preferences; `AccountController` cung cấp GET/POST/DELETE liên kết, GET/PUT preferences, POST tạm khóa/yêu cầu xóa; `AccountSelfServiceImpl` xác nhận mật khẩu, thu hồi toàn bộ phiên/tăng token version. Profile trả avatar/cờ trạng thái, có guard xác thực để token cũ không gây NPE. Google/GitHub login dùng provider id và email đã xác minh, chặn provider đã hủy liên kết; social user mới chưa có mật khẩu; mật khẩu đặt/đổi ghi cờ.
- FE: `CandidateAccountPage` dùng toàn bộ nguồn dữ liệu thật, điểm/tips động, avatar reload, preferences lưu, liên kết Google/GitHub, Danger Zone modal + notice login. Model/service/context/controller cập nhật cho contract; tests mới ở `src/utils/accountSecurity.test.ts`.
- Không thêm LinkedIn. “Yêu cầu xóa” là soft delete có thể khôi phục, không phải xóa vật lý; preferences là dữ liệu lưu, không có dịch vụ gửi thông báo mới.

## 5. File Changes

| Status | File(s) | Description |
|---|---|---|
| M | BE `ProfileController`, `ProfileResponse`, `User`, auth implementations/interfaces/tests | Profile, cờ mật khẩu, OAuth login và guard |
| A | BE `AccountController`, `AccountSelfService*`, `OauthIdentity`, `OauthLoginSupport`, DTO/entity/repo, `V29__account_self_service.sql` | Self-service backend + unit tests |
| M | FE `CandidateAccountPage`, `Api.model`, `auth.service`, `AuthContext`, `useAuthController`, `LoginPage`, `AdminAccountSettingsPage` | Giao diện + client/notice |
| A | FE `accountSecurity.ts`, `accountSecurity.test.ts`, `spec/features/complete-account-page.md`, `.reports/features/complete-account-page/{ux-ui,design}.md` | Điểm/gợi ý + spec/UX/UI |
| M | FE `spec/INDEX.md` | Thay mô tả cũ của `/account` |
| A | BE `.reports/features/complete-account-page/*` | AC, report, screenshot |

## 6. Review Results

- Verdict: Approve for local implementation; live provider OAuth remains unverified.
- Critical/High: none outstanding.
- High fixed: `GithubAuthInterfaceImpl.java` không còn tin `/user.email` công khai khi auto-link; bắt buộc email `verified=true` từ `/user/emails`, thêm regression test.
- Medium fixed: `ProfileController.java` thêm `@PreAuthorize` cho profile, token đã thu hồi không còn NPE 500; lỗi xác minh link trong `AccountSelfServiceImpl.java` dùng 400 thay vì 401 để không kích hoạt refresh/redirect nhầm.
- Copy fixed: bỏ nhãn “& dữ liệu luyện tập” ở Danger Zone vì thao tác hiện là đánh dấu tài khoản xóa, không chứng minh dữ liệu đã bị xóa vật lý.

## 7. Testing Results

### Unit/Build Tests

- BE: `docker exec aiinterview-backend-dev mvn -q -Dtest='AccountSelfServiceImplTest,GoogleAuthInterfaceImplTest,GithubAuthInterfaceImplTest,LoginInterfaceImplTest,TwoFactorServiceImplTest,PasswordResetServiceImplTest,UserServiceImplTest' test` — pass.
- FE: `npx tsc --noEmit` — pass; `CI=true npm test -- --watchAll=false` — 9 suites / 49 tests pass; `npm run build` — compiled with existing ESLint warnings outside scope.
- `git diff --check` hai repo — không có lỗi whitespace.

### API Tests

Script local (ngoài repo, không chứa secret) `C:\Users\huy\AppData\Local\Temp\opencode\verify-account.ps1`: **28/28 PASS** trên stack Docker. Kiểm tra profile/default/saving prefs, validation, links/unlink/last-provider, lỗi Google/GitHub 400, deactivation/relogin, soft delete/token revoke. Không dùng script tạo OAuth credential thật.

| Endpoint | Method | Expected | Actual | Result |
|---|---|---|---|---|
| `/api/user/profile` | GET | flags/avatar; token revoked 401 | đúng; 401 sau tạm khóa/xóa | PASS |
| `/api/user/notification-preferences` | GET/PUT | default, persist, thiếu field 400 | đúng | PASS |
| `/api/user/oauth-links` | GET/POST/DELETE | 2 provider; token/code sai 400; guard unlink | đúng; connected rows mô phỏng DB local | PASS |
| `/api/user/deactivate` | POST | sai mật khẩu 400; đúng thu hồi phiên | đúng | PASS |
| `/api/user/account/delete` | POST | password + `XOA`; soft delete, token cũ 401 | đúng | PASS |

### Browser

Local `/account` bằng probe user: score 50 “Khá”, pill email verified, email/SĐT thật; ba công tắc lưu/reload; avatar PNG upload/reload/xóa; QR 2FA có secret/OTP input; modal Google; modal hủy Google + đổi sang chưa kết nối; sai mật khẩu tạm khóa vẫn ở modal, đúng mật khẩu đưa `/login` có notice, đăng nhập lại vào được và `deactivatedAt` rỗng. Ảnh toàn trang lưu cùng report.

### Docker Rebuild (required)

- Command: `.\dev.ps1 restart -Build` tại `D:\AI-Interview-Platform`
- Result: build hai image + recreate FE/BE/DB thành công, DB healthy. BE khởi động chậm do compile 568 source/92 test source; health kiểm tra riêng sau khi khởi động.

## 8. Open Issues / Follow-ups

1. Google GSI local trả 403 nếu origin `http://localhost:3000` chưa cho phép; GitHub callback cũng cần redirect `/account` trong cấu hình OAuth app. Cần test live với tài khoản/credentials được cấp phép trước khi tuyên bố OAuth thành công end-to-end.
2. Testcontainers integration test không thể chạy từ backend container dev thiếu Docker socket; host không có Maven. Unit + API E2E thay thế.
3. `Notification.permission` chỉ là trạng thái browser; ba preferences chỉ được lưu, chưa có worker gửi thông báo/email hay thay đổi hành vi tuyển dụng ở module khác.
4. Không commit/push/merge ở lần bàn giao này; chờ người dùng review và yêu cầu “gộp nhánh”.
