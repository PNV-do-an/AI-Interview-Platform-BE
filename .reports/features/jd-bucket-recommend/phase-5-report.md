# Báo cáo hoàn thành 013 — Gợi ý JD theo NEED HAVE / GOOD TO HAVE

- Type: feature · Branch: `feature/jd-bucket-recommend` · Slug: `jd-bucket-recommend`
- Date: 2026-12-02 · Trạng thái: **HOÀN THÀNH phần code + kiểm chứng end-to-end** (chưa push)
- Nguồn: `specs/013-jd-bucket-recommend/{spec,plan}.md`, `.reports/features/jd-bucket-recommend/acceptance-criteria.md` (37 AC)

## 1. Kết luận

| Hạng mục | Kết quả |
|---|---|
| Build + test tự động | `mvn -o -B test` → **723 test, 0 failure, 0 error** (trước Phase 4: 182 error) |
| Harness offline | extra 208/208, core 124/124 |
| Kiểm thử HTTP thật | **23 PASS / 1 FAIL / 1 N/A**; 1 FAIL đã sửa (403) |
| Migration | Flyway V11→V16 chạy sạch trên schema trống, `ddl-auto=validate` qua |
| Working tree | Sạch, 19 commit ahead `origin/feature/jd-bucket-recommend` (chưa push) |

## 2. Phạm vi đã giao

| Nhóm | Nội dung |
|---|---|
| Lưu trữ | `jd_skill_set(jd_id UNIQUE, need_have, good_to_have, updated_at)` — V14 |
| Nhập JD | `POST/PUT /api/v1/admin/jds`: STAFF/ADMIN, 1 dòng/JD, chuẩn hoá skill key, chặn bản trùng NEED/GOOD |
| Nhóm CHUNG | Tính lúc đọc: giao 100% trong `positionKey + level` → fallback `positionKey` → `"_"` |
| Chấm điểm | NEED = 3 (chung = riêng), GOOD = 1, score 1 chữ số thập phân; không lọc NEED, không lọc level |
| Gợi ý | `GET /api/v1/jobs/jd-recommendations` (`jobId?`, `group?`, `limit?`), sort 5 khoá, CV rỗng ⇒ `400 "Hãy Scan CV trước"` |
| Chi tiết | `GET /api/v1/jobs/{jobId}` trả `needHaveMissing`, `goodToHaveMatched`, `meetsAllNeedHave`, `levelGap` |
| Kiểm duyệt | `JdPolicyScreener` 4 tiêu chí (score 100 − 25×fail); timeline `SUBMITTED/RESUBMITTED/WITHDRAWN/APPROVED/REJECTED/**PUBLISHED**` |
| Quyền | STAFF chỉ sửa/rút/xoá JD **của mình** (403); `status` chỉ ADMIN đặt (STAFF ⇒ 403); JWT bắt buộc ở `/positions/options` |

## 3. Commit trong các vòng review (10 commit, không gộp)

| Commit | Nội dung |
|---|---|
| `2d93e5b` | fix(admin): chống XSS, tách mốc PUBLISHED, chặn sửa JD người khác |
| `e198b6b` | fix(job): LIKE escape `!` cho dropdown vị trí |
| `77a1883` | docs: đồng bộ AC 34-37 và D-11 |
| `92df248` | chore(test): cập nhật rebuild-main, đăng ký test sanitizer |
| `03888b7` | fix(admin): mở rộng enum action PUBLISHED, giữ đuôi văn bản khi làm sạch |
| `0506f39` | docs: FR-011 chỉ ADMIN được đặt status JD |
| `17867d4` | fix(db): chuyển 7 cột enum của `question`, `question_set`, `skill_subtopic` (V16) |
| `6b892f1` | fix(job): trả 403 khi thao tác JD không phải chủ sở hữu |
| `0547c63` | fix(test): kỳ vọng 403 + dọn `user_session` trước khi xoá user |
| `37aede7` | fix(test): ma trận quyền 10 module |

## 4. Kiểm chứng end-to-end (Phase 4)

Môi trường: Maven 3.10.2 (`~/.m2/wrapper/dists/...`), JDK 17, Docker Desktop + MySQL 8.0 ở cổng 3307, schema sạch `ai_interview_test`.

| Kịch bản | Kỳ vọng | Thực tế |
|---|---|---|
| Tạo JD (STAFF) | 201 + skill chuẩn hoá | 201, `java/spring boot/mysql`, `safetyScore=75` |
| Tạo JD (candidate) | 403 | 403 |
| STAFF gửi `status=DRAFT` | 403 | 403 |
| Không JWT gọi `/positions/options` | 401 | 401 |
| STAFF B sửa/xoá JD của A | 403 | 403 (trước là 400/404) |
| XSS trong desc/location | strip, location rỗng | Đã strip, `location=null` |
| Timeline sau publish | `PUBLISHED` + actor STAFF | Đúng, `content=[]` không lẫn KPI duyệt |
| `jd-recommendations` có CV | buckets đủ 3 nhóm, score 1 số lẻ | `100.0`, `90.9`, `group=true` 1 JD/nhóm |
| `limit=999` / `jobId=9999` / `group` sai | clamp 1..50 / 404 / 400 | Đúng |
| CV rỗng | 400 "Hãy Scan CV trước" | Đúng |
| LIKE payload `%`, `_`, `!` | 200, không 500 | Đúng |
| ADMIN đặt `status=DRAFT` | 200 | 200 |

## 5. Lỗi phát hiện & đã sửa (3 vòng Security + CodeReview)

| Mức | Lỗi | Sửa |
|---|---|---|
| Critical | ENUM `job_moderation_records.action` thiếu `PUBLISHED` ⇒ INSERT bị MySQL strict từ chối, rollback cả POST/PUT JD | V15 |
| Critical | Baseline V13 tạo 7 cột `varchar` cho field `@Enumerated` ⇒ DB dựng mới **không boot** | V16 |
| High | Sanitizer bị bypass (entity/`<svg>`), và bản sửa cắt mất đuôi văn bản (`a<b` → `a`) | `JobTextSanitizer` + test |
| High | STAFF sửa được JD người khác (404/200) | owner-scope + 403 |
| High | STAFF tự gửi `status` để bỏ qua duyệt | ADMIN-only status |
| Medium | Dropdown vị trí dùng LIKE không escape (`%`, `_`) và không giới hạn `q` | escape `!` + `@Size` |
| Medium | Báo cáo kiểm duyệt lẫn JD tự publish vào KPI duyệt | tách action `PUBLISHED` |
| Medium | `AdminPositionServiceImpl` gọi query đã đổi `escape '!'` mà không nhân đôi `!` | escape đầu vào |
| Low | Tài liệu FR-011 / AC 34-37 lệch code | cập nhật spec |

## 6. Nợ kỹ thuật còn lại (đề xuất nhánh riêng)

| # | Việc | Nguồn | Ưu tiên | Ước lượng |
|---|---|---|---|---|
| 1 | `GET /api/v1/admin/jds/{id}` chưa có ⇒ FE không đọc được `requiredSkills` của JD để sửa (hiện 405, chỉ xem qua `/jobs/{id}`) | 013 | P1 | S |
| 2 | Thiếu test HTTP cho AC-05/31/32/34/35/36/37 (mới có unit/harness) | Review 013 | P1 | M |
| 3 | `TopCvImportServiceImpl.stripHtml`: decode **sau** khi strip, 6 field JSON-LD không sanitize ⇒ stored XSS (013 mở endpoint cho STAFF nên rủi ro tăng) | Security C-1 | P0 | S |
| 4 | Ứng viên nhập tay (`applyWizardFields`) ghi HTML thô, `JobRequest` không `@Size` | Security H-1' | P0 | S |
| 5 | STAFF tự duyệt JD của mình (`reviewJob` không chặn self-approval) | Security H-2 | P0 | S |
| 6 | `JwtUtil` có secret fallback hard-code khi thiếu env | Security H-3 | P0 | S |
| 7 | Crawler ghi `APPROVED`/actor `ADMIN` thay vì `PUBLISHED`/actor thật ⇒ KPI sai | Security M-1 | P1 | S |
| 8 | CORS `*` + credentials; public search chưa escape/không bound; tin `X-Forwarded-For`; `JobDetailResponse` lộ `employerEmail`/`reviewNote`; input không giới hạn | Security M-2..M-6 | P2 | M |
| 9 | Hai quy ước LIKE escape cùng tồn tại; transaction bao cả HTTP call ở crawler; `canManage(null)` lộ oracle; default dev trong `application.yml`; `anyRequest().permitAll()` | Security L | P3 | M |

Đề xuất: mục 3-7 gom vào nhánh `fix/jd-publish-hardening` (bảo mật, chạm luồng publish); mục 1-2 làm trên chính nhánh 013 trước khi merge; mục 8-9 để backlog.

## 7. Quyết định đã chốt (ghi để không tranh luận lại)

1. Điểm giữ 1 chữ số thập phân (57.1), không làm tròn về số nguyên.
2. CHUNG = **giao 100%** các NEED HAVE của JD trong nhóm, không phải tần suất.
3. Level không bao giờ lọc, chỉ dùng cho `levelGap` khi sort.
4. `group=true` khoá `goodToHaveKey + "@" + positionKey`, mỗi nhóm 1 JD.
5. STAFF luôn nhận `OPEN` khi tạo JD; `PUBLISHED` là mốc riêng trong timeline kiểm duyệt.
6. `/recommendations` và `/{id}/match` giữ ở trạng thái deprecated, `/market` giữ nguyên.

## 8. Bước tiếp theo

1. (tuỳ chọn) Push `feature/jd-bucket-recommend` + mở PR — cần duyệt.
2. Làm mục 1-2 tại chỗ (endpoint admin detail + test HTTP cho 7 AC).
3. Tách nhánh `fix/jd-publish-hardening` cho mục 3-7.
