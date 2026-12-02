# Acceptance Criteria v2 — 013 Gợi ý JD theo NEED HAVE / GOOD TO HAVE

- Type: feature · Branch: `feature/jd-bucket-recommend` · Slug: `jd-bucket-recommend`
- Date: 2026-12-01 (v2 — sửa theo trao đổi: STAFF nhập bộ kỹ năng, 1 dòng/JD, CHUNG tính lúc đọc)
- Nguồn: `specs/013-jd-bucket-recommend/{spec,plan}.md` (v2)

## 0. Quyết định đã chốt

| Hạng mục | Giá trị |
|---|---|
| Lưu trữ | `jd_skill_set(jd_id UNIQUE, need_have, good_to_have, updated_at)` — 1 dòng/JD, 2 cột JSON (mapped TEXT) |
| Ai nhập | STAFF/ADMIN qua `POST/PUT /api/v1/admin/jds`; import TopCV/ITviec mở thêm cho STAFF |
| NEED HAVE | Bắt buộc ≥ 1, do STAFF nhập; hệ thống tách CHUNG (giao 100% trong nhóm) / RIÊNG |
| GOOD TO HAVE | Tuỳ chọn; rỗng ⇒ `goodToHaveKey = "NOTHING"` |
| Nhóm CHUNG | `positionKey + level` → fallback `positionKey` → fallback `"_"` |
| Trọng số | NEED HAVE = 3 (chung = riêng), GOOD TO HAVE = 1 |
| Lọc | Không lọc NEED HAVE, không lọc level |
| CV rỗng | `400 "Hãy Scan CV trước"` |
| Sort | `score ↓` (null cuối) → `(needCount+goodCount) ↓` → `\|levelGap\| ↑` → `title ↑` → `jobId ↑` |
| group=true | Khoá `goodToHaveKey + "@" + positionKey` |
| `/positions/*` | Giữ, `/recommendations` + `/{id}/match` deprecated; `/market` giữ |

## 1. User stories

| Mã | Story | Ưu tiên |
|---|---|---|
| US-01 | STAFF tạo JD với 2 bộ kỹ năng, vị trí và level chọn từ dropdown danh mục | P0 |
| US-02 | STAFF cào JD từ TopCV/ITviec rồi bổ sung 2 bộ kỹ năng cho JD đó | P0 |
| US-03 | Candidate có CV nhận danh sách JD `OPEN` xếp theo độ khớp có trọng số 3/1 | P0 |
| US-04 | Candidate thấy mỗi JD: NEED HAVE còn thiếu, GOOD TO HAVE đã trùng, cờ `meetsAllNeedHave` | P0 |
| US-05 | JD không có yêu cầu đặc biệt vẫn hiện với `NOTHING` | P0 |
| US-06 | `group=true` cho danh sách đa dạng theo `goodToHaveKey + position` | P0 |
| US-07 | Candidate xem chi tiết 1 JD (`GET /{jobId}`) trước khi ứng tuyển | P1 |

## 2. Acceptance criteria

### A. Nhập JD (STAFF)

- **AC-01** Given STAFF gọi `POST /api/v1/admin/jds` với `title`, `positionId`, `level`, `needHave[]`
  When hợp lệ
  Then `201`; `job_descriptions` có bản ghi mới và `jd_skill_set` có đúng 1 dòng với 2 bộ đã chuẩn hoá.
- **AC-02** Given `needHave` rỗng hoặc chỉ gồm chuỗi trắng When gọi POST/PUT Then `400`, không tạo bản ghi.
- **AC-03** Given cùng một kỹ năng có ở `needHave` và `goodToHave` Then chỉ giữ ở `goodToHave`,
  `needHave` không chứa key đó.
- **AC-04** Given `needHave = ["Java 17", "Java", "REST API", "RESTful APIs"]` Then lưu 2 phần tử
  (`java`, `rest api`), `name` lấy theo lần xuất hiện đầu tiên.
- **AC-05** Given role `ROLE_USER` gọi `POST /api/v1/admin/jds` Then `403`; Given `ROLE_STAFF` Then `201`,
  JD có `status = OPEN` ngay (không qua duyệt), `employer` là chính STAFF đó và `positionCatalogId`
  lưu đúng vị trí chọn từ dropdown; Given STAFF gửi kèm `status = DRAFT` Then `403` (chỉ ADMIN đặt
  trạng thái — AC-36).
- **AC-06** Given STAFF gọi `POST /api/v1/admin/jobs/import/topcv/auto` Then được phép (không còn ADMIN-only);
  JD import về chưa có `jd_skill_set` ⇒ response có cảnh báo "cần bổ sung bộ kỹ năng".
- **AC-31** Given JD `42` do STAFF A đăng, STAFF B gọi `PUT /api/v1/admin/jds/42` Then `404`
  (`"Không tìm thấy JD: 42"`) — không xác nhận id đó có thật; Given ADMIN gọi cùng request Then `200`
  (sửa được mọi JD).
- **AC-32** Given STAFF tạo JD qua `POST /api/v1/admin/jds` Then JD có `aiSafetyScore` khác null và có
  đúng 1 `job_moderation_records` với `action = PUBLISHED`, `actorRole = STAFF`; response có
  `moderation.checks[]` (mỗi phần tử `key`, `label`, `passed`, `note`) và `moderation.safetyScore` khớp
  `aiSafetyScore`. `status` vẫn `OPEN` — không phát sinh vòng duyệt.
- **AC-33** Given `title` hoặc `description` chứa `<script>alert(1)</script>` Then nội dung lưu vào DB
  không còn thẻ/nội dung script (đã strip trước khi ghi), tên kỹ năng cũng được strip tương tự.
  Payload mã hoá entity (`&#60;img src=x onerror=…&#62;`, `&lt;script&gt;`, `&amp;lt;script&amp;gt;`)
  và thẻ không đóng (`<img src=x onerror=1`) cũng phải bị dọn; `a < b`, `C#`, `C++` giữ nguyên.
- **AC-34** Given STAFF B gọi `PUT /api/v1/jobs/{id}` trên JD của STAFF A Then bị từ chối (`400`
  `"Bạn không có quyền thao tác trên tin tuyển dụng này"`); chủ JD và ADMIN vẫn sửa được.
- **AC-35** Given STAFF/ADMIN tự đăng JD qua `POST/PUT /api/v1/admin/jds` Then lịch sử kiểm duyệt có
  `action = PUBLISHED` và `countByAction(APPROVED)` **không** tăng (APPROVED chỉ dành cho quyết định duyệt thật).
- **AC-36** Given STAFF gửi `status` khác `OPEN` (DRAFT/CLOSED/PENDING_APPROVAL) Then `403`
  `"Chỉ ADMIN được đặt trạng thái JD"`; Given ADMIN gửi cùng giá trị Then `200` và giữ đúng trạng thái.
- **AC-37** Given `location`/`salaryRange`/`employmentType` chứa thẻ HTML Then bị strip trước khi lưu;
  chuỗi rỗng sau strip lưu `null` (ba trường tuỳ chọn, không ném `400`).

### B. Dropdown vị trí / level

- **AC-07** Given `GET /api/v1/positions/options?q=back` Then `200`, chỉ trả vị trí đang active có tên khớp,
  mỗi phần tử có `positionId`, `name`, `key`, `level` (level của đúng dòng catalog — catalog không có
  danh sách level); response có thêm `availableLevels[]` (intern…principal) một lần để FE dựng dropdown.
- **AC-08** Given `q` rỗng Then trả tối đa `limit` (mặc định 20, chặn 1..50) theo alphabet;
  Given không JWT Then `401`.

### C. CHUNG / RIÊNG tính lúc đọc

- **AC-09** Given 3 JD cùng `positionId`+level, NEED HAVE `{java, spring, sql}`, `{java, spring}`, `{java, sql}`
  Then `java` là CHUNG ở cả 3; `spring`, `sql` là RIÊNG.
- **AC-10** Given 4 JD cùng nhóm, 3 JD có `docker`, 1 JD không Then `docker` là RIÊNG ở 3 JD (75% không đủ).
- **AC-11** Given nhóm chỉ 1 JD Then CHUNG rỗng, toàn bộ NEED HAVE là RIÊNG.
- **AC-12** Given nhóm `positionId` có 1 JD ở Middle và 1 JD ở Senior Then nhóm theo `position+level` < 2
  ⇒ fallback nhóm `position` và vẫn tính được CHUNG giữa 2 JD đó. `positionKey` chỉ lấy từ
  `position_catalog.slug`; JD chưa gán `positionId` ⇒ `"_"` và toàn bộ NEED HAVE là RIÊNG (không dùng
  chuỗi `position` tự do để gom nhóm).
- **AC-13** Given đang có CHUNG gồm `java`, Thêm 1 JD mới cùng nhóm không có `java` When đọc lại ngay
  Then `java` thành RIÊNG ở mọi JD của nhóm (không cần job định kỳ, không có dữ liệu cũ).
- **AC-14** Given JD bị `CLOSED` Then nó ra khỏi nhóm và CHUNG được tính lại ngay trong request đó.

### D. Điểm số

- **AC-15** Given NEED HAVE 1 khớp/1 không khớp, GOOD TO HAVE 1 khớp
  Then `score = 100 × (3+1)/(3+3+1) = 57.1` (làm tròn 1 chữ số thập phân).
- **AC-16** Given JD có `needHave` rỗng (dữ liệu cũ, `requiredSkills` cũng rỗng)
  Then `score = null`, JD xếp cuối, không 500, `meetsAllNeedHave = true`, `buckets` rỗng.
- **AC-17** Given JD cũ chưa có `jd_skill_set` nhưng có `requiredSkills = "Java, Spring Boot"`
  Then dùng `requiredSkills` làm NEED HAVE, GOOD TO HAVE rỗng, có log WARN.
- **AC-18** Given hai JD cùng `score` nhưng JD A có 8 yêu cầu, JD B có 3 yêu cầu Then A đứng trước
  (tie-break tổng số yêu cầu giảm dần).

### E. Định danh & group

- **AC-19** Given JD có GOOD TO HAVE rỗng Then `goodToHaveKey = "NOTHING"`, vẫn nằm trong danh sách.
- **AC-20** Given GOOD TO HAVE = `{kubernetes, docker}` Then `goodToHaveKey = "docker|kubernetes"`.
- **AC-21** Given 2 JD cùng NEED HAVE, GOOD TO HAVE khác nhau (`docker` vs `kubernetes`)
  Then `group=false` trả 2 dòng; `group=true` trả 1 dòng mỗi khoá `goodToHaveKey@position`.
- **AC-22** Given 2 JD `NOTHING` khác vị trí Then `group=true` vẫn trả 2 dòng (khoá có `positionKey`).

### F. Endpoint gợi ý

- **AC-23** Given user chưa có CV/kỹ năng Then `400 "Hãy Scan CV trước"` (không trả `[]`).
- **AC-24** Given JD không tồn tại hoặc `DRAFT`/`PENDING_APPROVAL`/`CLOSED`/xoá mềm When `GET /{jobId}`
  Then `404` cùng một message.
- **AC-25** Given `limit` âm/0 → 1; `limit=500` → 50; thiếu → 10; `group=abc` → `400`.
- **AC-26** Given `group=true` và `limit=10` có 30 JD nhưng 12 nhóm Then trả 10 nhóm (cắt **sau** khi nhóm).
- **AC-27** Given không JWT Then `401` cho cả 2 endpoint gợi ý.
- **AC-28** Given gọi 2 lần liên tiếp với dữ liệu không đổi Then JSON giống nhau cả nội dung và thứ tự.

### G. Không hồi quy

- **AC-29** Given `/api/v1/positions/recommendations` và `/{id}/match` vẫn trả đúng contract cũ
  Then test cũ xanh; log INFO đánh dấu đã deprecated.
- **AC-30** Given `/api/v1/positions/market` Then không đổi hành vi và không bị deprecated.

## 3. Edge cases phải xử lý

1. `position_catalog` trống/ít ⇒ `positionId` cho phép null, `groupKey = "_"`, toàn bộ NEED HAVE RIÊNG.
2. JD import có `position` chuỗi tự do không khớp catalog ⇒ STAFF phải chọn `positionId` khi bổ sung;
   chưa chọn thì xử lý như (1).
3. `level` ngoài enum (`"2 năm"`, `"Thực tập"`) ⇒ `levelGap = null`, xếp sau nhóm cùng score.
4. `requiredSkills` fallback chứa category rác (`"IT Software"`) ⇒ vẫn nạp nhưng log WARN theo JD.
5. Kỹ năng chỉ khác hoa/thường hoặc gạch nối ⇒ cùng key, đếm 1 lần.
6. Implied skill một chiều (CV `SQL` không khớp JD `MySQL`) ⇒ FE không được nói "thiếu MySQL".
7. JD bị xoá cứng ⇒ `jd_skill_set` xoá theo (FK cascade); xoá mềm ⇒ loại khỏi nhóm, giữ dữ liệu.
8. Hai request đồng thời cùng đọc ⇒ không ghi DB trong luồng đọc nên không có race unique.
9. `PUT` JD đổi `positionId`/`level` ⇒ CHUNG của cả nhóm cũ và mới thay đổi ngay lần đọc kế tiếp.
10. `limit` sau khi group ⇒ không trả thiếu dòng.

## 4. Non-functional

- ≤ 4 query/request (CV, user_skill, JD+skill set join fetch, catalog) cho ≤ 200 JD; p95 ≤ 1.5s.
- Không gọi AI, 0 token; không phụ thuộc mạng ngoài.
- Migration `V14__jd_skill_set.sql` chạy được trên DB dev đã có V1..V13; `ddl-auto: validate` không lỗi.
- Log INFO/request: `userId`, `jdScanned`, `jdServed`, `groupCount`, `fallbackCount`, thời gian.
- Docs: `docs/api-inventory.csv` +4 dòng, `spec/known-gaps.md` bullet 013, ghi chú deprecate.

## 5. Rủi ro

| # | Rủi ro | Mức | Giảm thiểu |
|---|---|---|---|
| R1 | Nhóm < 2 JD ⇒ không bao giờ có CHUNG | Cao | Seed ≥ 2 JD/nhóm khi demo; log khi `common` rỗng |
| R2 | STAFF nhập kỹ năng rác (`"IT Software"`) | TB | Validate độ dài/số từ; hiển thị lại bộ kỹ năng cho STAFF sửa |
| R3 | JD cũ chưa bổ sung bộ kỹ năng ⇒ score null hàng loạt | TB | Log `fallbackCount`; màn admin liệt kê JD thiếu dữ liệu |
| R4 | Nới quyền STAFF sai phạm vi | TB | Chỉ mở `/admin/jds/**` + `/admin/jobs/import/**`, test 403 cho USER |
| R5 | Hai nguồn sự thật (`/positions` vs `jd_skill_set`) | TB | Deprecate có lộ trình, ghi `known-gaps` |
| R6 | `score` bị hiểu là điểm năng lực | TB | Trả breakdown theo bucket + `meetsAllNeedHave`, FE ghi "độ khớp yêu cầu" |

## 6. Phasing

- **Lô A** schema + `JdSkillSetService` (+ test) — commit riêng.
- **Lô B** API STAFF + dropdown + nới quyền import (+ test) — commit riêng.
- **Lô C** `JdMatchService` + 2 endpoint + `@Deprecated` `/positions` (+ test) — commit riêng.
- **Lô D** docs (api-inventory, known-gaps) — commit riêng.
