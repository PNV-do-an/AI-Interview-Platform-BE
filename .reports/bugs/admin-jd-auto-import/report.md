# Admin tự động lấy JD (TopCV/ITviec) bị lỗi

- Type: bug
- Scope: Full-stack (BE + FE)
- Repo: AI-Interview-Platform-BE + AI-Interview-Platform-FE
- Branch: `feature/ai-live-voice-interview`
- Slug: `admin-jd-auto-import`
- Date: 2026-12-15
- Status: Partial — có fallback dùng được ngay; nút "tự động" hoàn toàn vẫn cần dịch vụ scraping/proxy/cookie

## 1. Requirement

Fix lỗi "lấy JD tự động" ở màn kiểm duyệt của admin (nút TopCV tự động / ITviec tự động).

## 2. Root cause

TopCV và ITviec đều trả **HTTP 403 (Cloudflare chặn bot)** cho mọi client không phải trình duyệt thật:
- Từ container backend: `topcv HTTP 403`, `itviec HTTP 403`.
- Từ host (PowerShell/Invoke-WebRequest): 403 với cả trang chủ, trang danh sách và RSS.
- Reader proxy công khai (r.jina.ai) cũng chỉ nhận được trang challenge "Just a moment...".

Đây không phải lỗi logic: `TopCvImportServiceImpl` đã bắt 403 và gợi ý cấu hình `TOPCV_COOKIE`, `TOPCV_PROXY_URL`, `TOPCV_SCRAPER_API_URL`. ITviec còn trả HTTP 103 (Early Hints) khi bị chặn.

## 3. What was fixed

1. **Fallback import từ HTML** (mới, dùng được ngay, không cần dịch vụ ngoài):
   - BE: `POST /api/v1/admin/jobs/import/html` body `{url, html}` → dùng lại toàn bộ parser hiện có (JSON-LD/OG/meta), tạo JD + moderation record như luồng URL.
   - FE: khối "Import từ HTML" trong panel Cào dữ liệu của `/admin/job-approvals` (URL + textarea HTML + nút).
   - Workflow: admin mở trang chi tiết tin tuyển dụng bằng trình duyệt (qua được Cloudflare), Ctrl+U/lưu trang rồi dán HTML.
2. Thông điệp lỗi 403 gợi ý thêm cách Import từ HTML.
3. **Forward cấu hình `TOPCV_*` vào container**: trước đây `application.yml` đọc `TOPCV_COOKIE/PROXY_URL/SCRAPER_API_URL/USER_AGENT` nhưng không compose file nào truyền biến vào backend, nên cấu hình trong `.env` không có tác dụng. Đã thêm vào `docker-compose.dev.yml`, root `docker-compose.yml` và `AI-Interview-Platform-BE/docker-compose.yml`; `TopCvImportServiceImpl` cũng fallback UA mặc định khi biến rỗng.

## 4. Testing

| Case | Expected | Actual | Result |
|---|---|---|---|
| `POST /admin/jobs/import/html` với HTML JSON-LD đầy đủ | Tạo JD | jobId=2, title "Senior Java Developer", company "Test Corp", location "Hà Nội, VN", salary "20000000 - 35000000 VND / MONTH", skills java/spring/spring boot/mysql/docker/ci/cd/microservices | PASS |
| URL trang danh sách | 400 hướng dẫn | 400 "Hãy dán HTML của trang chi tiết..." | PASS (code) |
| Nút TopCV/ITviec tự động | Lấy JD | vẫn 403 từ Cloudflare | BLOCKED — cần scraper API/proxy/cookie |

Dữ liệu test (JD 1, 2 + moderation record) đã xoá khỏi DB dev sau khi kiểm tra.

## 5. Open Issues / Follow-ups

1. Muốn nút **tự động** hoạt động: cấu hình `TOPCV_SCRAPER_API_URL` (ScraperAPI/ScrapingBee...), `TOPCV_PROXY_URL`, hoặc `TOPCV_COOKIE` (cf_clearance + cùng UA/IP). Code đã hỗ trợ sẵn 3 biến này.
2. ITviec trả HTTP 103 khi bị chặn — thông báo hiện tại là "trả về HTTP 103"; có thể cải thiện thành thông báo Cloudflare thân thiện hơn.
